"""Reusable Qt-free streaming chat client for Arena / parity tools.

Supports:
- OpenAI-compatible endpoints (incl. Pollinations free, Ollama, LM Studio, Custom)
- Google Gemini's OpenAI-compatible endpoint
- Anthropic native ``/v1/messages`` SSE
- GitHub Copilot token exchange + client headers
- keyless providers from the ported 252-entry catalog
"""

from __future__ import annotations

import json
import os
import threading
import time
from typing import Callable

import requests

from cellium.core.utils import (
    PROVIDER_DEFS,
    copilot_github_token,
    copilot_headers,
    exchange_copilot_token,
    get_network_timeout,
    normalize_google_model_id,
)
from cellium.core.provider_catalog import provider_protocol, provider_requires_key

_CACHE: dict[str, tuple[str, float]] = {}


class ChatCancelled(Exception):
    """Raised when the caller's stop event interrupts a stream."""


def _copilot_bearer(settings: dict) -> str:
    key = "github-copilot-token"
    cached = _CACHE.get(key)
    if cached and cached[1] - time.time() > 90:
        return cached[0]
    github_token = copilot_github_token(settings)
    if not github_token:
        return ""
    if github_token.startswith(("gho_", "ghp_", "ghu_", "github_pat_")):
        token, expires = exchange_copilot_token(github_token)
    else:
        token, expires = github_token, time.time() + 600
    if token:
        _CACHE[key] = (token, float(expires or (time.time() + 600)))
    return token or ""


def resolve_route(
    settings: dict,
    provider: str,
    model: str = "",
    api_key: str | None = None,
    base_url: str | None = None,
    protocol: str | None = None,
) -> dict:
    """Resolve a provider name into endpoint + auth + protocol details."""
    settings = settings or {}
    provider = str(provider or "").strip()
    if not provider:
        raise ValueError("No provider selected.")
    pdef = dict(PROVIDER_DEFS.get(provider, {}))
    catalog_protocol = provider_protocol(provider, PROVIDER_DEFS)
    catalog_requires = provider_requires_key(provider, PROVIDER_DEFS)
    resolved_base = (
        str(base_url or "").strip()
        or str((settings.get("custom_provider_urls") or {}).get(provider, "") or "").strip()
        or str(pdef.get("base_url", "") or "").strip()
    )
    if not resolved_base:
        raise ValueError(f"Provider {provider!r} has no base URL.")
    resolved_protocol = str(protocol or pdef.get("protocol") or catalog_protocol or "openai").strip().lower()
    requires_key = bool(pdef.get("requires_key", catalog_requires))
    key = str(api_key if api_key is not None else
              ((settings.get("user_custom_keys") or {}).get(provider, "") or "")).strip()
    if provider == "GitHub Copilot":
        requires_key = True
        key = _copilot_bearer(settings) or key
    if requires_key and not key:
        raise RuntimeError(f"No API key configured for {provider}. Add it in Model Hub.")
    resolved_model = str(model or "").strip()
    if not resolved_model:
        models = list(settings.get("all_discovered_models", {}).get(provider) or [])
        if not models:
            models = list(pdef.get("default_models") or [])
        resolved_model = models[0] if models else ""
    if provider == "Google Gemini" and resolved_model:
        resolved_model = normalize_google_model_id(resolved_model)
    return {
        "provider": provider,
        "model": resolved_model,
        "base_url": resolved_base.rstrip("/"),
        "api_key": key,
        "requires_key": requires_key,
        "protocol": resolved_protocol,
        "is_copilot": provider == "GitHub Copilot" or "api.githubcopilot.com" in resolved_base.lower(),
    }


def _thinking(
    settings: dict,
    provider: str,
    model: str,
    base_url: str,
    api_key: str,
    is_copilot: bool,
    protocol: str,
    resolved_base: str,
) -> dict:
    return {
        "provider": provider,
        "model": model,
        "base_url": base_url,
        "api_key": api_key,
        "is_copilot": is_copilot,
        "protocol": protocol,
        "resolved_base": resolved_base,
    }


def _build_openai_headers(route: dict, stream: bool = True) -> dict:
    headers = {
        "Content-Type": "application/json",
        "Accept": "text/event-stream" if stream else "application/json",
        "User-Agent": "Cel.Cellium-PC/2612.22.1",
    }
    if route.get("is_copilot"):
        headers.update(copilot_headers(route["api_key"]))
    elif route.get("api_key"):
        headers["Authorization"] = f"Bearer {route['api_key']}"
    return headers


def _extract_delta(obj: dict) -> str:
    try:
        choice = (obj.get("choices") or [{}])[0]
        delta = choice.get("delta") or {}
        content = delta.get("content")
        if isinstance(content, list):
            return "".join(
                str(part.get("text", ""))
                for part in content
                if isinstance(part, dict) and part.get("type") in (None, "text", "output_text")
            )
        if content:
            return str(content)
        # Some non-stream / proxy shapes put text in message/content.
        if not delta:
            msg = choice.get("message") or {}
            if msg.get("content"):
                return str(msg["content"])
            if choice.get("text"):
                return str(choice["text"])
    except Exception:
        pass
    return ""


def _openai_stream(route: dict, messages: list[dict], settings: dict, on_delta=None, stop_event=None, temperature=0.7, max_tokens=None) -> str:
    base = route["resolved_base"] if "resolved_base" in route else route["base_url"]
    endpoint = base if base.endswith("/chat/completions") else base + "/chat/completions"
    payload: dict = {
        "model": route["model"],
        "messages": messages,
        "temperature": float(temperature),
        "stream": True,
    }
    if max_tokens:
        payload["max_tokens"] = int(max_tokens)
    # Thinking level from settings (optional; disabled when default/auto).
    try:
        from cellium.core.utils import build_online_thinking_params, thinking_level_key
        level = thinking_level_key(settings.get("thinking_level", "auto"))
        if level not in ("auto", "off", "") and not route.get("is_copilot"):
            payload.update(build_online_thinking_params(route["provider"], route["model"], level))
    except Exception:
        pass
    timeout = max(10, int(get_network_timeout(settings, 60)))
    headers = _build_openai_headers(route, stream=True)
    if stop_event is not None and stop_event.is_set():
        raise ChatCancelled()
    resp = requests.post(endpoint, headers=headers, json=payload, stream=True, timeout=(15, timeout))
    try:
        if resp.status_code != 200:
            text = resp.text or ""
            raise RuntimeError(f"HTTP {resp.status_code}: {text[:500]}")
        ctype = (resp.headers.get("Content-Type") or "").lower()
        if "application/json" in ctype and "event-stream" not in ctype:
            obj = resp.json()
            text = _extract_delta(obj).strip()
            if text and on_delta:
                on_delta(text)
            return text
        parts: list[str] = []
        for raw in resp.iter_lines(decode_unicode=True):
            if stop_event is not None and stop_event.is_set():
                raise ChatCancelled()
            if not raw:
                continue
            line = raw.strip()
            if not line.startswith("data:"):
                continue
            data_str = line[5:].strip()
            if data_str == "[DONE]":
                break
            if not data_str:
                continue
            try:
                obj = json.loads(data_str)
            except Exception:
                continue
            if isinstance(obj, dict) and obj.get("error"):
                err = obj["error"]
                msg = err.get("message") if isinstance(err, dict) else str(err)
                raise RuntimeError(str(msg)[:500])
            delta = _extract_delta(obj)
            if delta:
                parts.append(delta)
                if on_delta:
                    on_delta(delta)
        return "".join(parts).strip()
    finally:
        try:
            resp.close()
        except Exception:
            pass


def _anthropic_stream(route: dict, messages: list[dict], settings: dict, on_delta=None, stop_event=None, temperature=0.7, max_tokens=None) -> str:
    base = route["resolved_base"] if "resolved_base" in route else route["base_url"]
    endpoint = base if base.endswith("/messages") else base + "/messages"
    system_parts = []
    chat_messages = []
    for msg in messages:
        role = str(msg.get("role") or "user")
        content = msg.get("content", "")
        if isinstance(content, list):
            content = " ".join(str(p.get("text", "")) for p in content if isinstance(p, dict))
        if role == "system":
            if content:
                system_parts.append(str(content))
        elif role in ("user", "assistant"):
            chat_messages.append({"role": role, "content": str(content)})
    if not chat_messages:
        chat_messages = [{"role": "user", "content": "Hello"}]
    payload: dict = {
        "model": route["model"],
        "max_tokens": int(max_tokens or settings.get("output_max_tokens", 4096) or 4096),
        "messages": chat_messages,
        "temperature": float(temperature),
        "stream": True,
    }
    if system_parts:
        payload["system"] = "\n\n".join(system_parts)
    headers = {
        "x-api-key": route["api_key"],
        "anthropic-version": "2023-06-01",
        "content-type": "application/json",
        "accept": "text/event-stream",
        "User-Agent": "Cel.Cellium-PC/2612.22.1",
    }
    timeout = max(10, int(get_network_timeout(settings, 60)))
    if stop_event is not None and stop_event.is_set():
        raise ChatCancelled()
    resp = requests.post(endpoint, headers=headers, json=payload, stream=True, timeout=(15, timeout))
    try:
        if resp.status_code != 200:
            text = resp.text or ""
            raise RuntimeError(f"HTTP {resp.status_code}: {text[:500]}")
        parts: list[str] = []
        for raw in resp.iter_lines(decode_unicode=True):
            if stop_event is not None and stop_event.is_set():
                raise ChatCancelled()
            if not raw:
                continue
            line = raw.strip()
            if not line.startswith("data:"):
                continue
            data_str = line[5:].strip()
            if not data_str or data_str == "[DONE]":
                continue
            try:
                obj = json.loads(data_str)
            except Exception:
                continue
            etype = obj.get("type")
            if etype == "content_block_delta":
                delta = obj.get("delta") or {}
                text = delta.get("text") or delta.get("thinking") or ""
                if text:
                    parts.append(str(text))
                    if on_delta:
                        on_delta(str(text))
            elif etype == "error":
                err = obj.get("error") or {}
                raise RuntimeError(str(err.get("message") if isinstance(err, dict) else err)[:500])
        return "".join(parts).strip()
    finally:
        try:
            resp.close()
        except Exception:
            pass


def stream_chat(
    settings: dict,
    messages: list[dict],
    provider: str,
    model: str = "",
    *,
    api_key: str | None = None,
    base_url: str | None = None,
    protocol: str | None = None,
    on_delta: Callable[[str], None] | None = None,
    stop_event: threading.Event | None = None,
    temperature: float = 0.7,
    max_tokens: int | None = None,
) -> str:
    """Stream one chat turn and return the complete reply text."""
    route = resolve_route(settings, provider, model, api_key=api_key, base_url=base_url, protocol=protocol)
    if not route.get("model"):
        raise RuntimeError(f"No model selected for {provider}.")
    if route["protocol"] == "anthropic" or "anthropic.com" in route["base_url"].lower():
        return _anthropic_stream(route, messages, settings, on_delta=on_delta, stop_event=stop_event, temperature=temperature, max_tokens=max_tokens)
    return _openai_stream(route, messages, settings, on_delta=on_delta, stop_event=stop_event, temperature=temperature, max_tokens=max_tokens)


def complete_chat(settings: dict, messages: list[dict], provider: str, model: str = "", **kwargs) -> str:
    kwargs.pop("on_delta", None)
    return stream_chat(settings, messages, provider, model, **kwargs)
