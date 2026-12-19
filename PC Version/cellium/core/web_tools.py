"""Keyless web search, URL reader and stock image search for Cellium PC.

Pure Python / Qt-free. Ported from Android ``ai/WebToolsClient.kt``:
- parallel Google News RSS + Bing RSS + DuckDuckGo HTML, merged and ranked
- DuckDuckGo Lite fallback, Wikipedia last-resort
- readable URL extraction (scripts/styles stripped)
- Wikimedia Commons keyless image search
"""

from __future__ import annotations

import concurrent.futures
import html as _html
import json
import re
import urllib.parse
from typing import Any

import requests

UA = (
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
)
UA_BOT = "Cel.Cellium-PC/2612.19.0 (+https://github.com/HenryJayZ)"
DEFAULT_TIMEOUT = 14

_STOP_WORDS = {
    "the", "and", "for", "with", "that", "this", "from", "about", "what", "when",
    "where", "which", "who", "how", "why", "are", "was", "were", "will", "into",
    "over", "after", "have", "has", "been", "news", "latest", "info", "search",
}


def strip_html(raw: str) -> str:
    text = str(raw or "")
    text = re.sub(r"<script\b[^>]*>[\s\S]*?</script>", " ", text, flags=re.I)
    text = re.sub(r"<style\b[^>]*>[\s\S]*?</style>", " ", text, flags=re.I)
    text = re.sub(r"<noscript\b[^>]*>[\s\S]*?</noscript>", " ", text, flags=re.I)
    text = re.sub(r"<[^>]+>", " ", text)
    text = _html.unescape(text)
    return re.sub(r"\s+", " ", text).strip()


def _extract_xml_tag(block: str, tag: str) -> str:
    rx = re.compile(
        rf"<{re.escape(tag)}\b[^>]*>(?:<!\[CDATA\[)?([\s\S]*?)(?:\]\]>)?</{re.escape(tag)}>",
        re.I,
    )
    m = rx.search(block)
    return m.group(1).strip() if m else ""


def _parse_rss(xml: str, max_results: int, tag_prefix: str = "") -> list[dict]:
    results: list[dict] = []
    for match in re.finditer(r"<item\b[^>]*>([\s\S]*?)</item>", xml, flags=re.I):
        if len(results) >= max_results:
            break
        block = match.group(1)
        title = strip_html(_extract_xml_tag(block, "title"))
        link = _extract_xml_tag(block, "link")
        desc = strip_html(_extract_xml_tag(block, "description"))
        pub = _extract_xml_tag(block, "pubDate")
        if not title or not link:
            continue
        snippet = " ".join(part for part in (tag_prefix, f"({pub})" if pub else "", desc or title) if part).strip()
        results.append({"title": title, "url": link, "snippet": snippet[:400]})
    return results


def _search_google_news(query: str, max_results: int) -> list[dict]:
    try:
        url = (
            "https://news.google.com/rss/search?q="
            + urllib.parse.quote_plus(query)
            + "&hl=en-US&gl=US&ceid=US:en"
        )
        resp = requests.get(url, headers={"User-Agent": UA}, timeout=DEFAULT_TIMEOUT)
        if resp.status_code != 200:
            return []
        return _parse_rss(resp.text, max_results, tag_prefix="[News] ")
    except Exception:
        return []


def _search_bing_rss(query: str, max_results: int) -> list[dict]:
    try:
        url = (
            "https://www.bing.com/search?q="
            + urllib.parse.quote_plus(query)
            + f"&format=rss&count={min(10, max_results + 2)}"
        )
        resp = requests.get(
            url,
            headers={"User-Agent": UA, "Accept": "application/rss+xml, application/xml, text/xml, */*"},
            timeout=DEFAULT_TIMEOUT,
        )
        if resp.status_code != 200:
            return []
        return _parse_rss(resp.text, max_results)
    except Exception:
        return []


def _unwrap_ddg(raw: str) -> str:
    m = re.search(r"[?&]uddg=([^&]+)", raw)
    if m:
        return urllib.parse.unquote(m.group(1))
    return "https:" + raw if raw.startswith("//") else raw


def _search_ddg_html(query: str, max_results: int) -> list[dict]:
    try:
        resp = requests.get(
            "https://html.duckduckgo.com/html/",
            params={"q": query},
            headers={"User-Agent": UA, "Accept-Language": "en-US,en;q=0.9"},
            timeout=DEFAULT_TIMEOUT,
        )
        if resp.status_code != 200:
            return []
        html_text = resp.text
        link_rx = re.compile(
            r"""<a[^>]*class=['"][^'"]*result__a[^'"]*['"][^>]*href=['"]([^'"]+)['"][^>]*>([\s\S]*?)</a>""",
            re.I,
        )
        snip_rx = re.compile(
            r"""<(?:a|div)[^>]*class=['"][^'"]*result__snippet[^'"]*['"][^>]*>([\s\S]*?)</(?:a|div)>""",
            re.I,
        )
        links = link_rx.findall(html_text)
        snippets = [strip_html(m) for m in snip_rx.findall(html_text)]
        out = []
        for i, (href, title_html) in enumerate(links[:max_results]):
            title = strip_html(title_html)
            url = _unwrap_ddg(_html.unescape(href.strip()))
            if title and url:
                out.append(
                    {
                        "title": title,
                        "url": url,
                        "snippet": snippets[i] if i < len(snippets) else "",
                    }
                )
        return out
    except Exception:
        return []


def _search_ddg_lite(query: str, max_results: int) -> list[dict]:
    try:
        resp = requests.get(
            "https://lite.duckduckgo.com/lite/",
            params={"q": query},
            headers={"User-Agent": UA},
            timeout=DEFAULT_TIMEOUT,
        )
        if resp.status_code != 200:
            return []
        html_text = resp.text
        link_rx = re.compile(
            r"""<a[^>]*class=['"]result-link['"][^>]*href=['"]([^'"]+)['"][^>]*>([\s\S]*?)</a>""",
            re.I,
        )
        snip_rx = re.compile(
            r"""<td[^>]*class=['"]result-snippet['"][^>]*>([\s\S]*?)</td>""",
            re.I,
        )
        links = link_rx.findall(html_text)
        snippets = [strip_html(m) for m in snip_rx.findall(html_text)]
        return [
            {
                "title": strip_html(title_html) or f"Result {i + 1}",
                "url": _unwrap_ddg(_html.unescape(href.strip())),
                "snippet": snippets[i] if i < len(snippets) else "",
            }
            for i, (href, title_html) in enumerate(links[:max_results])
        ]
    except Exception:
        return []


def _search_wikipedia(query: str, max_results: int) -> list[dict]:
    try:
        resp = requests.get(
            "https://en.wikipedia.org/w/api.php",
            params={
                "action": "query",
                "list": "search",
                "srsearch": query,
                "srlimit": max_results,
                "format": "json",
            },
            headers={"User-Agent": UA_BOT},
            timeout=DEFAULT_TIMEOUT,
        )
        if resp.status_code != 200:
            return []
        rows = ((resp.json() or {}).get("query") or {}).get("search") or []
        out = []
        for row in rows:
            title = str(row.get("title") or "").strip()
            if not title:
                continue
            out.append(
                {
                    "title": title,
                    "url": "https://en.wikipedia.org/wiki/" + urllib.parse.quote(title.replace(" ", "_")),
                    "snippet": "[Wikipedia fallback] " + strip_html(str(row.get("snippet") or "")),
                }
            )
        return out[:max_results]
    except Exception:
        return []


def _rank_dedupe(query: str, pool: list[tuple[dict, int]], max_results: int) -> list[dict]:
    terms = [
        t for t in re.split(r"[^a-z0-9.+-]+", query.lower())
        if len(t) >= 2 and t not in _STOP_WORDS
    ]
    terms = list(dict.fromkeys(terms))
    seen_urls: set[str] = set()
    seen_titles: set[str] = set()
    scored: list[tuple[int, dict]] = []
    for hit, base in pool:
        url = str(hit.get("url") or "").strip()
        title = str(hit.get("title") or "").strip()
        snippet = str(hit.get("snippet") or "").strip()
        norm_url = url.lower().split("#", 1)[0].rstrip("/")
        norm_title = re.sub(r"[^a-z0-9]+", " ", title.lower()).strip()[:72]
        if not norm_url or norm_url in seen_urls:
            continue
        seen_urls.add(norm_url)
        if len(norm_title) >= 16:
            if norm_title in seen_titles:
                continue
            seen_titles.add(norm_title)
        title_l = title.lower()
        snip_l = snippet.lower()
        score = base
        matched = 0
        for term in terms:
            if term in title_l:
                score += 18
                matched += 1
            elif term in snip_l:
                score += 8
                matched += 1
        if len(terms) >= 2 and matched == len(terms):
            score += 24
        elif len(terms) >= 3 and matched >= len(terms) - 1:
            score += 14
        if snip_l.startswith("[news]"):
            score += 10
        if "2026" in title_l or "2026" in snip_l:
            score += 16
        elif "2025" in title_l or "2025" in snip_l:
            score += 5
        if len(snippet) < 24:
            score -= 5
        scored.append((score, hit))
    scored.sort(key=lambda pair: pair[0], reverse=True)
    return [hit for _score, hit in scored[:max_results]]


def search_web(query: str, max_results: int = 8, timeout: float = 16.0) -> list[dict]:
    """Keyless multi-source web search. Always returns a list (possibly empty)."""
    query = str(query or "").strip()
    if not query:
        return []
    per_source = max(6, min(10, max_results + 2))
    news: list[dict] = []
    bing: list[dict] = []
    ddg: list[dict] = []
    with concurrent.futures.ThreadPoolExecutor(max_workers=3) as pool:
        futs = {
            pool.submit(_search_google_news, query, per_source): "news",
            pool.submit(_search_bing_rss, query, per_source): "bing",
            pool.submit(_search_ddg_html, query, per_source): "ddg",
        }
        for fut in concurrent.futures.as_completed(futs):
            kind = futs[fut]
            try:
                rows = fut.result()
            except Exception:
                rows = []
            if kind == "news":
                news = rows
            elif kind == "bing":
                bing = rows
            else:
                ddg = rows
    raw_pool: list[tuple[dict, int]] = []
    for i, hit in enumerate(news):
        raw_pool.append((hit, 14 - min(i, 8)))
    for i, hit in enumerate(bing):
        raw_pool.append((hit, 12 - min(i, 8)))
    for i, hit in enumerate(ddg):
        raw_pool.append((hit, 11 - min(i, 8)))
    if len(raw_pool) < 3:
        for i, hit in enumerate(_search_ddg_lite(query, per_source)):
            raw_pool.append((hit, 9 - min(i, 6)))
    if raw_pool:
        ranked = _rank_dedupe(query, raw_pool, max_results)
        if ranked:
            return ranked
    return _search_wikipedia(query, max_results)


def format_search_results(results: list[dict]) -> str:
    if not results:
        return "No results found."
    lines = []
    for i, hit in enumerate(results, 1):
        title = str(hit.get("title") or "Untitled").strip()
        url = str(hit.get("url") or "").strip()
        snippet = str(hit.get("snippet") or "").strip()
        block = f"{i}. {title}\n   {url}"
        if snippet:
            block += f"\n   {snippet}"
        lines.append(block)
    return "\n\n".join(lines)


def read_url(raw_url: str, max_chars: int = 6500, timeout: float = 20.0) -> str:
    """Fetch a URL and return readable text (<= max_chars)."""
    url = str(raw_url or "").strip()
    if not url:
        raise ValueError("URL is empty.")
    if not re.match(r"^https?://", url, flags=re.I):
        url = "https://" + url
    resp = requests.get(
        url,
        headers={"User-Agent": UA, "Accept": "text/html,application/xhtml+xml,text/plain,application/json;q=0.9,*/*;q=0.8"},
        timeout=timeout,
        allow_redirects=True,
    )
    if resp.status_code >= 400:
        raise RuntimeError(f"URL HTTP {resp.status_code}")
    ctype = (resp.headers.get("Content-Type") or "").lower()
    if "application/json" in ctype:
        try:
            raw = json.dumps(resp.json(), ensure_ascii=False, indent=2)
        except Exception:
            raw = resp.text
        return raw[:max_chars].strip()
    if "text/plain" in ctype:
        return resp.text[:max_chars].strip()
    # Avoid decoding giant binary responses.
    raw = resp.content[:2_000_000].decode(resp.encoding or "utf-8", errors="replace")
    cleaned = strip_html(raw)
    return cleaned[:max_chars].strip()


def search_web_images(query: str, max_results: int = 3, timeout: float = 18.0) -> list[dict]:
    """Free keyless stock/web image search via Wikimedia Commons."""
    query = str(query or "").strip()
    if not query:
        return []
    try:
        resp = requests.get(
            "https://commons.wikimedia.org/w/api.php",
            params={
                "action": "query",
                "generator": "search",
                "gsrnamespace": 6,
                "gsrsearch": query,
                "gsrlimit": max(10, max_results * 4),
                "prop": "imageinfo",
                "iiprop": "url|mime",
                "iiurlwidth": 960,
                "format": "json",
            },
            headers={"User-Agent": UA_BOT},
            timeout=timeout,
        )
        if resp.status_code != 200:
            return []
        pages = (((resp.json() or {}).get("query") or {}).get("pages") or {})
        hits: list[dict] = []
        for page in pages.values():
            if not isinstance(page, dict):
                continue
            title = str(page.get("title") or "").removeprefix("File:")
            infos = page.get("imageinfo") or []
            info = infos[0] if infos and isinstance(infos[0], dict) else {}
            mime = str(info.get("mime") or "").lower()
            if mime not in ("image/jpeg", "image/png", "image/webp"):
                continue
            img_url = str(info.get("thumburl") or info.get("url") or "")
            if not img_url:
                continue
            hits.append(
                {
                    "title": title,
                    "image_url": img_url,
                    "source_url": str(info.get("descriptionurl") or ""),
                }
            )
            if len(hits) >= max_results:
                break
        return hits
    except Exception:
        return []
