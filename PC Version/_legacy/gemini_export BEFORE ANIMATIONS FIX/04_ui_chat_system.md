# 04 Ui Chat System

*Auto-exported from Cellium for Gemini review*

---

## `cellium/ui/chat/__init__.py`

```python

```

---

## `cellium/ui/chat/bubble.py`

```python
#!/usr/bin/env python3
"""
CelStudio Cerebrium - Native PySide6 Desktop Application
Liquid Glass UI, Neon Glow Saturation & Dynamic Color-Shifting Wallpaper Engine
100% LGPL PySide6 Standard | Central Venv | Strict Signals
Telegram-Style Glass Input | Inbuilt Emoji Picker | Multi-Engine STT | 100% Inbuilt Views
Animal Crossing / Scratchin Melodi Musical Cel Voice | Cozy Sound System | Zero Popups
"""

import sys
import os
import io
import json
import time
import tempfile
import uuid
import base64
import hashlib
import threading
import requests
import urllib.request
import urllib.error
import subprocess
import math
import gc
import wave
import struct
import ctypes
import re
import shutil
import html
import queue
from pathlib import Path
from datetime import datetime
import numpy as np
from PySide6.QtWidgets import QTextEdit

# ============================================================
# GLOBAL REAL-TIME LOGGING SYSTEM - Immediate stdout/stderr flush
# ============================================================
_original_print = print

# --- CROSS IMPORTS ---
from cellium.ui.chat.glass import *
from cellium.core.logger import *
from cellium.core.config import *
from cellium.core.utils import *
from cellium.core.tools import *
from cellium.services.sound_engine import *
from cellium.services.ai_llama import *
from cellium.services.audio_stt import *
from cellium.services.audio_tts import *
from cellium.services.ai_workers import *

class MessageBubble(QWidget):
    def __init__(self, role, content, meta=None, glass_opacity=0.72, accent_color="#C084FC",
                 attached_images=None, attached_files=None, is_ghost=False, parent=None):
        super().__init__(parent)
        self.role = role
        self.content = content
        self.meta = meta or {}
        self.glass_opacity = glass_opacity
        self.accent_color = accent_color
        self.attached_images = attached_images or []
        self.attached_files = attached_files or []
        self.is_ghost = is_ghost
        self.body_label = None
        self.info_card = None
        self.info_expanded = False
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.setSizePolicy(QSizePolicy.Policy.Preferred, QSizePolicy.Policy.Minimum)
        self.setMinimumWidth(200)
        self.setMaximumWidth(820)
        self.init_ui()

    def update_stream_text(self, text):
        self.content = text
        if self.body_label:
            self.body_label.setText(text)
        self.updateGeometry()
        self.adjustSize()
        if self.width() > 0:
            self.setFixedHeight(self.heightForWidth(self.width()))
        self.update()

    def init_ui(self):
        is_user = (self.role == "user")
        self.layout_v = QVBoxLayout(self)
        self.layout_v.setContentsMargins(14, 10, 14, 10)
        self.layout_v.setSpacing(6)

        hdr_layout = QHBoxLayout()
        hdr_layout.setContentsMargins(0, 0, 0, 0)
        hdr_layout.setSpacing(8)

        name = "You" if is_user else "Cel"
        name_lbl = QLabel(name)
        name_lbl.setStyleSheet("font-weight: bold; font-size: 11px; color: #A8C7FA; border: none; background: transparent;")

        time_str = self.meta.get("time", datetime.now().strftime("%H:%M"))
        time_lbl = QLabel(time_str)
        time_lbl.setStyleSheet("font-size: 10px; color: #7C6F98; border: none; background: transparent;")

        hdr_layout.addWidget(name_lbl)
        hdr_layout.addWidget(time_lbl)

        if self.is_ghost:
            ghost_badge = QLabel("🛑 [Stopped - Temporary preview]")
            ghost_badge.setStyleSheet("font-size: 10px; font-weight: bold; color: #F87171; border: none;")
            hdr_layout.addWidget(ghost_badge)

        if not is_user:
            self.btn_info = QPushButton("✦ Info")
            self.btn_info.setToolTip("✨ View token statistics, generation speed & model capabilities")
            self.btn_info.setStyleSheet("""
                QPushButton {
                    background: rgba(138, 43, 226, 0.25);
                    border: 1px solid rgba(192, 132, 252, 0.35);
                    border-radius: 5px;
                    padding: 1px 8px;
                    font-size: 10px;
                    font-weight: bold;
                    color: #E3E3E3;
                }
                QPushButton:hover {
                    background: rgba(138, 43, 226, 0.55);
                    color: #FFFFFF;
                }
            """)
            self.btn_info.clicked.connect(self.toggle_info_card)
            hdr_layout.addWidget(self.btn_info)

            # Copy Bubble Text button
            btn_copy = QPushButton(); btn_copy.setIcon(QIcon(str(ASSETS_DIR / "gemini_copy.svg"))); btn_copy.setIconSize(QSize(16, 16))
            btn_copy.setFixedSize(24, 22)
            btn_copy.setToolTip("📋 Copy message to clipboard")
            btn_copy.setStyleSheet("background: transparent; color: #A78BFA; border: none; font-size: 12px;")
            btn_copy.clicked.connect(lambda: (
                QApplication.clipboard().setText(self.content),
                self.chat_app.show_toast("Copied to clipboard! 📋", icon="📋") if self.chat_app else None
            ))
            hdr_layout.addWidget(btn_copy)

        hdr_layout.addStretch()
        self.layout_v.addLayout(hdr_layout)

        if self.attached_images:
            for img_path in self.attached_images:
                if os.path.exists(img_path):
                    pix = QPixmap(img_path)
                    if not pix.isNull():
                        img_lbl = QLabel()
                        scaled = pix.scaledToWidth(min(380, pix.width()), Qt.TransformationMode.SmoothTransformation)
                        img_lbl.setPixmap(scaled)
                        img_lbl.setStyleSheet("border-radius: 10px; border: 1px solid rgba(255,255,255,0.1);")
                        self.layout_v.addWidget(img_lbl)

        if self.attached_files:
            for f_info in self.attached_files:
                f_card = QFrame()
                f_card.setStyleSheet("background: rgba(0,0,0,0.35); border: 1px solid rgba(255,255,255,0.08); border-radius: 8px;")
                f_h = QHBoxLayout(f_card)
                f_h.setContentsMargins(8, 6, 8, 6)
                f_lbl = QLabel(f"📄 {f_info.get('name', 'File')} ({f_info.get('size_str', '')})")
                f_lbl.setStyleSheet("font-size: 11px; color: #81C784; font-weight: bold; border: none;")
                f_h.addWidget(f_lbl)
                self.layout_v.addWidget(f_card)

        display_text = self.content
        if is_user and display_text.startswith("Name - "):
            display_text = display_text.split("Prompt - ", 1)[-1]

        if not is_user and not display_text:
            self.body_label = QLabel("Cel is thinking... 💭✨")
            self.body_label.setWordWrap(True)
            self.body_label.setStyleSheet("color: #C084FC; font-size: 14px; font-style: italic; border: none; background: transparent;")
            self.layout_v.addWidget(self.body_label)
        else:
            self._render_markdown(display_text)

        self.adjustSize()
        self.updateGeometry()

    def _render_markdown(self, text: str):
        """Render markdown text with full support for code blocks, tables, etc.

        Uses the shared `format_cel_markdown` pipeline (mistune with Qt and
        escaped-<pre> fallbacks plus theme injection). This method previously
        ran its own weaker regex converter, which is why headings, tables,
        task lists and emphasis never rendered in message bodies.
        """
        from cellium.core.utils import format_cel_markdown
        html_content = format_cel_markdown(text)
        # Split by our custom code block markers to handle them as interactive widgets
        self._render_html_with_code_blocks(html_content)

    def _markdown_to_html(self, text: str) -> str:
        """Convert markdown to HTML (lightweight, no external deps)."""
        import re
        
        # First, extract and protect code blocks
        code_blocks = []
        def protect_code(match):
            lang = match.group(1).strip() if match.group(1) else ""
            code = match.group(2).rstrip()
            code_blocks.append((lang, code))
            return f"{{{{CODE_BLOCK_{len(code_blocks)-1}}}}}"
        
        # Protect fenced code blocks
        text = re.sub(r'```(\w*)\n(.*?)\n```', protect_code, text, flags=re.DOTALL)
        
        # Protect inline code
        inline_codes = []
        def protect_inline(match):
            inline_codes.append(match.group(1))
            return f"{{{{INLINE_CODE_{len(inline_codes)-1}}}}}"
        text = re.sub(r'`([^`\n]+)`', protect_inline, text)
        
        # Headers
        text = re.sub(r'^#{1,6}\s+(.+)$', lambda m: f'<h{len(m.group(0))-len(m.group(1))}>{self._escape_html(m.group(1))}</h{len(m.group(0))-len(m.group(1))}>', text, flags=re.MULTILINE)
        
        # Bold and italic
        text = re.sub(r'\*\*(.+?)\*\*', r'<b>\1</b>', text)
        text = re.sub(r'__(.+?)__', r'<b>\1</b>', text)
        text = re.sub(r'\*(.+?)\*', r'<i>\1</i>', text)
        text = re.sub(r'_(.+?)_', r'<i>\1</i>', text)
        
        # Strikethrough
        text = re.sub(r'~~(.+?)~~', r'<s>\1</s>', text)
        
        # Links
        text = re.sub(r'\[([^\]]+)\]\(([^)]+)\)', r'<a href="\2" style="color:#C084FC;">\1</a>', text)
        
        # Images
        text = re.sub(r'!\[([^\]]*)\]\(([^)]+)\)', r'<img src="\2" alt="\1" style="max-width:100%;height:auto;border-radius:8px;">', text)
        
        # Blockquotes
        text = re.sub(r'^>\s*(.+)$', r'<blockquote style="border-left:3px solid #9333EA;padding-left:12px;margin:8px 0;color:#A78BFA;font-style:italic;">\1</blockquote>', text, flags=re.MULTILINE)
        
        # Horizontal rule
        text = re.sub(r'^---+\s*$', '<hr style="border:none;border-top:1px solid #9333EA;margin:16px 0;">', text, flags=re.MULTILINE)
        
        # Unordered lists
        text = re.sub(r'^\s*[-*+]\s+(.+)$', r'<li>\1</li>', text, flags=re.MULTILINE)
        text = re.sub(r'(<li>.*</li>\n?)+', r'<ul style="margin:8px 0;padding-left:24px;">\g<0></ul>', text)
        
        # Ordered lists
        text = re.sub(r'^\s*\d+\.\s+(.+)$', r'<li>\1</li>', text, flags=re.MULTILINE)
        text = re.sub(r'(<li>.*</li>\n?)+', r'<ol style="margin:8px 0;padding-left:24px;">\g<0></ol>', text)
        
        # Tables
        text = self._convert_tables(text)
        
        # Paragraphs (split by double newline)
        paragraphs = text.split('\n\n')
        html_paragraphs = []
        for p in paragraphs:
            p = p.strip()
            if p and not p.startswith('<'):
                # Check if it's a list item or already handled
                if not (p.startswith('<li>') or p.startswith('<ul') or p.startswith('<ol') or p.startswith('<h') or p.startswith('<blockquote') or p.startswith('<hr') or p.startswith('<table')):
                    p = f'<p style="margin:8px 0;line-height:1.6;">{p}</p>'
            html_paragraphs.append(p)
        text = '\n\n'.join(html_paragraphs)
        
        # Restore inline code
        for i, code in enumerate(inline_codes):
            text = text.replace(f'{{{{INLINE_CODE_{i}}}}}', f'<code style="background:rgba(10,8,18,0.9);color:#4ADE80;padding:2px 6px;border-radius:4px;font-family:Consolas,monospace;">{self._escape_html(code)}</code>')
        
        # Restore code blocks
        for i, (lang, code) in enumerate(code_blocks):
            lang_class = f' class="language-{lang}"' if lang else ''
            text = text.replace(f'{{{{CODE_BLOCK_{i}}}}}', f'<pre{lang_class} style="background:rgba(10,8,18,0.95);border:1.5px solid #9333EA;border-radius:10px;padding:12px;overflow:auto;margin:12px 0;"><code>{self._escape_html(code)}</code></pre>')
        
        # Replace newlines with <br> for non-block elements
        text = text.replace('\n', '<br>')
        
        return text

    def _convert_tables(self, text: str) -> str:
        """Convert markdown tables to HTML tables."""
        import re
        lines = text.split('\n')
        in_table = False
        table_lines = []
        result = []
        
        for line in lines:
            if '|' in line and line.strip().startswith('|') and line.strip().endswith('|'):
                in_table = True
                table_lines.append(line)
            else:
                if in_table:
                    # Process collected table lines
                    result.append(self._table_to_html(table_lines))
                    table_lines = []
                    in_table = False
                result.append(line)
        
        if in_table:
            result.append(self._table_to_html(table_lines))
        
        return '\n'.join(result)

    def _table_to_html(self, lines: list) -> str:
        """Convert table lines to HTML table."""
        import re
        if len(lines) < 2:
            return '\n'.join(lines)
        
        # Parse header
        header_cells = [c.strip() for c in lines[0].strip('|').split('|')]
        # Parse separator (skip)
        # Parse data rows
        data_rows = []
        for line in lines[2:]:
            cells = [c.strip() for c in line.strip('|').split('|')]
            if len(cells) == len(header_cells):
                data_rows.append(cells)
        
        html = ['<table style="width:100%;border-collapse:collapse;margin:12px 0;font-size:13px;">']
        html.append('<thead><tr>')
        for cell in header_cells:
            html.append(f'<th style="border:1px solid #9333EA;padding:8px 12px;background:rgba(147,51,234,0.2);color:#F8F4FF;font-weight:600;">{self._escape_html(cell)}</th>')
        html.append('</tr></thead>')
        html.append('<tbody>')
        for row in data_rows:
            html.append('<tr>')
            for cell in row:
                html.append(f'<td style="border:1px solid #9333EA;padding:8px 12px;color:#E3E3E3;">{self._escape_html(cell)}</td>')
            html.append('</tr>')
        html.append('</tbody></table>')
        return ''.join(html)
    def _escape_html(self, text: str) -> str:
        """Escape text for safe insertion into the bubble's rich text.

        This was previously a chain of no-op replaces whose last two calls had a
        single argument, so it raised TypeError on *every* invocation and broke
        markdown rendering for any message containing a heading, table cell,
        inline-code span, or fenced code block.

        ``html.escape`` handles & < > " ' correctly and in the right order
        (& first, so entities are not double-escaped).
        """
        import html as _html
        return _html.escape("" if text is None else str(text), quote=True)
    def _render_html_with_code_blocks(self, html: str):
        """Render HTML, but extract <pre><code> blocks as interactive widgets."""
        import re
        # Find all <pre><code>...</code></pre> blocks
        # mistune emits <pre><code class="language-x">, so the <code> tag must be
        # allowed to carry attributes here or no block is ever split out.
        parts = re.split(r'(<pre[^>]*><code[^>]*>.*?</code></pre>)', html, flags=re.DOTALL)
        
        for idx, part in enumerate(parts):
            if not part:
                continue
            if part.startswith('<pre'):
                # Extract language and code
                lang_match = re.search(r'class="language-(\w+)"', part)
                lang = lang_match.group(1) if lang_match else ""
                code_match = re.search(r'<code[^>]*>(.*?)</code>', part, re.DOTALL)
                raw_code = code_match.group(1) if code_match else ""
                import html as _html_mod
                code = _html_mod.unescape(raw_code)
                
                # Create interactive code card
                card = QFrame()
                card.setStyleSheet("""
                    QFrame {
                        background: rgba(10, 8, 18, 0.95);
                        border: 1.5px solid #9333EA;
                        border-radius: 10px;
                    }
                """)
                card_v = QVBoxLayout(card)
                card_v.setContentsMargins(10, 8, 10, 8)
                card_v.setSpacing(4)

                c_hdr = QHBoxLayout()
                c_lbl = QLabel(f"⚡ {lang.upper()}" if lang else "⚡ CODE")
                c_lbl.setStyleSheet("color: #C084FC; font-weight: bold; font-size: 11px; border: none;")
                c_btn_copy = QPushButton("📋 Copy")
                c_btn_copy.setStyleSheet("padding: 2px 8px; font-size: 10px; background: rgba(255,255,255,0.08); border-radius: 4px; color: white; border: none;")
                c_btn_copy.clicked.connect(lambda _, b=code: (
                    QApplication.clipboard().setText(b),
                    self.chat_app.show_toast("Copied to clipboard! 📋", icon="📋") if self.chat_app else None
                ))
                c_hdr.addWidget(c_lbl)
                c_hdr.addStretch()
                c_hdr.addWidget(c_btn_copy)
                card_v.addLayout(c_hdr)

                code_edit = QTextEdit()
                code_edit.setPlainText(code)
                code_edit.setReadOnly(True)
                code_edit.setFont(QFont("Consolas", 10))
                code_edit.setStyleSheet("background: transparent; border: none; color: #4ADE80;")
                lines_count = code.count("\n") + 1
                code_edit.setFixedHeight(min(400, max(55, lines_count * 19 + 22)))
                card_v.addWidget(code_edit)
                self.layout_v.addWidget(card)
            else:
                # Regular HTML content - render as rich text
                if part.strip():
                    lbl = QLabel()
                    lbl.setTextFormat(Qt.TextFormat.RichText)
                    lbl.setText(part)
                    lbl.setWordWrap(True)
                    lbl.setTextInteractionFlags(Qt.TextInteractionFlag.TextSelectableByMouse | Qt.TextInteractionFlag.LinksAccessibleByMouse)
                    lbl.setOpenExternalLinks(True)
                    lbl.setStyleSheet("color: #F8F4FF; font-size: 14px; line-height: 1.5; border: none; background: transparent;")
                    self.layout_v.addWidget(lbl)
                    if self.body_label is None:
                        self.body_label = lbl

    def toggle_info_card(self):
        if not self.info_card:
            self.info_card = QFrame()
            self.info_card.setStyleSheet("""
                QFrame {
                    background: rgba(14, 10, 24, 0.95);
                    border: 1.5px solid #9333EA;
                    border-radius: 8px;
                }
                QLabel { color: #E9D5FF; font-size: 11px; border: none; background: transparent; }
            """)
            inf_v = QVBoxLayout(self.info_card)
            inf_v.setContentsMargins(12, 10, 12, 10)
            inf_v.setSpacing(5)

            model_name = self.meta.get("model") or "Cerebras Fast Cloud"
            # Clean up offline model names
            if "Offline" in model_name and ":" in model_name:
                model_name = model_name.split(":", 1)[1].strip()
                model_name = model_name.replace(".gguf", "").replace(".GGUF", "")
            turn_tokens = self.meta.get("turn_tokens", 0)
            think_time = self.meta.get("think_time", 0.0)
            speed = f"{turn_tokens / max(0.01, think_time):.1f}" if think_time else " - "

            for lbl_text in [
                f"🏷️ Model: <b>{model_name}</b>",
                f"🍪 Tokens: <b>{turn_tokens:,}</b> tokens",
                f"⏱️ Think Time: <b>{think_time}s</b>",
                f"⚡ Speed: <b>{speed} tok/s</b>",
                f"🕒 Timestamp: <b>{self.meta.get('time', datetime.now().strftime('%H:%M:%S'))}</b>"
            ]:
                lbl = QLabel(lbl_text)
                lbl.setTextFormat(Qt.TextFormat.RichText)
                inf_v.addWidget(lbl)

            # Words & Letters count
            words = len(self.content.split())
            letters = len(self.content)
            lbl_wl = QLabel(f"📝 Words: <b>{words:,}</b>  •  Letters: <b>{letters:,}</b>")
            lbl_wl.setTextFormat(Qt.TextFormat.RichText)
            inf_v.addWidget(lbl_wl)

            self.layout_v.addWidget(self.info_card)
            self.info_card.setVisible(True)
            self.info_expanded = True
            self.btn_info.setText("🔼 Info")
        else:
            self.info_expanded = not self.info_expanded
            self.info_card.setVisible(self.info_expanded)
            self.btn_info.setText("▲ Info" if self.info_expanded else "✦ Info")
        exact_h = self.heightForWidth(self.width())
        self.setFixedHeight(exact_h)
        self.updateGeometry()

        self.updateGeometry()
        self.adjustSize()

    def paintEvent(self, event):
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing)
        w, h = self.width(), self.height()
        r = 16.0
        rect = QRectF(1.5, 1.5, w - 3.0, h - 3.0)
        path = QPainterPath()

        if self.role == "user":
            path.moveTo(rect.left() + r, rect.top())
            path.lineTo(rect.right() - r, rect.top())
            path.quadTo(rect.right(), rect.top(), rect.right(), rect.top() + r)
            path.lineTo(rect.right(), rect.bottom() - 4.0)
            path.quadTo(rect.right(), rect.bottom(), rect.right() - 4.0, rect.bottom())
            path.lineTo(rect.left() + r, rect.bottom())
            path.quadTo(rect.left(), rect.bottom(), rect.left(), rect.bottom() - r)
            path.lineTo(rect.left(), rect.top() + r)
            path.quadTo(rect.left(), rect.top(), rect.left() + r, rect.top())

            bg = QColor(28, 20, 50, int(self.glass_opacity * 255))
            border = QColor(192, 132, 252, 90)
        else:
            path.moveTo(rect.left() + 4.0, rect.top())
            path.lineTo(rect.right() - r, rect.top())
            path.quadTo(rect.right(), rect.top(), rect.right(), rect.top() + r)
            path.lineTo(rect.right(), rect.bottom() - r)
            path.quadTo(rect.right(), rect.bottom(), rect.right() - r, rect.bottom())
            path.lineTo(rect.left() + r, rect.bottom())
            path.quadTo(rect.left(), rect.bottom(), rect.left(), rect.bottom() - r)
            path.lineTo(rect.left(), rect.top() + 4.0)
            path.quadTo(rect.left(), rect.top(), rect.left() + 4.0, rect.top())

            if self.is_ghost:
                bg = QColor(36, 16, 22, 225)
                border = QColor(239, 68, 68, 180)
            else:
                bg = QColor(14, 10, 24, int(min(0.94, self.glass_opacity + 0.14) * 255))
                border = QColor(147, 51, 234, 110)

        painter.setBrush(QBrush(bg))
        painter.setPen(QPen(border, 1.4))
        painter.drawPath(path)

# ------------------------------------------------------------------ STT Choice Comparison Card
class STTChoiceCard(GlassPanel):
    text_chosen = Signal(str)

    def __init__(self, parent=None):
        super().__init__(radius=16, parent=parent)
        self.setFixedHeight(145)
        self.setVisible(False)
        self.layout_v = QVBoxLayout(self)
        self.layout_v.setContentsMargins(14, 8, 14, 8)
        self.layout_v.setSpacing(6)

        hdr = QHBoxLayout()
        title = QLabel("🎙️ Multi-Engine STT Results (Select best to insert):")
        title.setStyleSheet("font-weight: bold; font-size: 12px; color: #C084FC; border: none;")
        hdr.addWidget(title)
        hdr.addStretch()

        btn_x = QPushButton(); btn_x.setIcon(QIcon(str(ASSETS_DIR / "gemini_close.svg"))); btn_x.setIconSize(QSize(16, 16))
        btn_x.setFixedSize(20, 20)
        btn_x.setStyleSheet("background: transparent; color: #C084FC; border: none; font-weight: bold;")
        btn_x.clicked.connect(lambda: self.setVisible(False))
        hdr.addWidget(btn_x)
        self.layout_v.addLayout(hdr)

        self.cards_scroll = QScrollArea()
        self.cards_scroll.setWidgetResizable(True)
        self.cards_scroll.setFrameShape(QFrame.Shape.NoFrame)
        self.cards_scroll.setStyleSheet("background: transparent; border: none;")

        self.cards_content = QWidget()
        self.cards_layout = QVBoxLayout(self.cards_content)
        self.cards_layout.setContentsMargins(0, 0, 0, 0)
        self.cards_layout.setSpacing(4)
        self.cards_scroll.setWidget(self.cards_content)
        self.layout_v.addWidget(self.cards_scroll)

    def show_results(self, results_dict):
        while self.cards_layout.count():
            item = self.cards_layout.takeAt(0)
            if item.widget():
                item.widget().deleteLater()

        for eng_name, trans_text in results_dict.items():
            row = QFrame()
            row.setStyleSheet("background: rgba(255,255,255,0.04); border-radius: 8px; padding: 4px;")
            r_h = QHBoxLayout(row)
            r_h.setContentsMargins(8, 4, 8, 4)
            r_h.setSpacing(10)

            eng_lbl = QLabel(f"<b>{eng_name}:</b>")
            eng_lbl.setStyleSheet("font-size: 11px; color: #E9D5FF; border: none;")
            txt_lbl = QLabel(trans_text)
            txt_lbl.setStyleSheet("font-size: 12px; color: #F8F4FF; border: none;")
            txt_lbl.setWordWrap(True)

            btn_use = QPushButton("Use / Edit")
            btn_use.setStyleSheet("""
                QPushButton {
                    background: qlineargradient(x1:0, y1:0, x2:1, y2:1, stop:0 #8A2BE2, stop:1 #A855F7);
                    color: white; border-radius: 6px; padding: 4px 10px; font-weight: bold; font-size: 11px; border: none;
                }
                QPushButton:hover { background: #C084FC; }
            """)
            btn_use.clicked.connect(lambda _, t=trans_text: self.choose_text(t))

            r_h.addWidget(eng_lbl)
            r_h.addWidget(txt_lbl, stretch=1)
            r_h.addWidget(btn_use)
            self.cards_layout.addWidget(row)

        self.setVisible(True)

    def choose_text(self, text):
        self.setVisible(False)
        self.text_chosen.emit(text)

# ------------------------------------------------------------------ Emoji & Kaomoji Picker Dock
class ChatBubbleBody(QLabel):
    def __init__(self, text="", parent=None):
        super().__init__(parent)
        self.setWordWrap(True)
        self.setTextFormat(Qt.TextFormat.RichText)
        self.setTextInteractionFlags(
            Qt.TextInteractionFlag.TextSelectableByMouse
            | Qt.TextInteractionFlag.LinksAccessibleByMouse
        )
        self.setOpenExternalLinks(True)
        self.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Preferred)
        self.font_size = self._resolve_initial_font_px(parent)
        self._target_w = 0
        bubble_font = QFont("Segoe UI", max(9, int(self.font_size * 0.8)))
        self.setFont(bubble_font)
        self.setStyleSheet(
            f"color: #F8F4FF; font-size: {self.font_size}px; line-height: 1.5; border: none; background: transparent;"
        )
        self._doc = QTextDocument(self)
        self._doc.setDocumentMargin(0)
        self._doc.setDefaultFont(bubble_font)
        self.raw_html = text
        if text:
            self.setHtmlText(text)

    @staticmethod
    def _resolve_initial_font_px(parent) -> int:
        """Bug #17: Inherit active window zoom & font_scale immediately at construction."""
        p = parent
        while p is not None:
            chat_app = getattr(p, "chat_app", None)
            win = chat_app if chat_app is not None else (p if hasattr(p, "BUBBLE_BASE_FONT_PX") else None)
            if win is not None and hasattr(win, "BUBBLE_BASE_FONT_PX"):
                try:
                    z = float(getattr(win, "zoom_level", 1.0) or 1.0)
                    fs = float(win.font_scale_factor()) if hasattr(win, "font_scale_factor") else 1.0
                    return max(9, int(round(win.BUBBLE_BASE_FONT_PX * z * fs)))
                except Exception:
                    break
            p = p.parentWidget() if hasattr(p, "parentWidget") else None
        return 14

    def set_font_scale(self, font_size: int):
        self.font_size = font_size
        self.setFont(QFont("Segoe UI", max(9, int(font_size * 0.8))))
        self.setStyleSheet(f"color: #F8F4FF; font-size: {font_size}px; line-height: 1.5; border: none; background: transparent;")
        if hasattr(self, "raw_html") and self.raw_html:
            self.setHtmlText(self.raw_html)

    def setHtmlText(self, html_content: str):
        self.raw_html = html_content
        bubble_font = self.font()
        self._doc.setDefaultFont(bubble_font)
        scaled_html = self._scale_inline_px(html_content, self.font_size)
        styled_html = f"<div style=\"font-family: 'Segoe UI', system-ui, sans-serif; font-size: {self.font_size}px; line-height: 1.48; color: #F8F4FF;\">{scaled_html}</div>"
        self._doc.setHtml(styled_html)
        self.setText(styled_html)
        self.updateGeometry()

    @staticmethod
    def _scale_inline_px(html_str: str, body_px: int) -> str:
        """Scale inline markdown tag font-sizes (h1-h6, code, table) proportionally with body_px."""
        if not html_str or body_px == 14:
            return html_str
        ratio = body_px / 14.0
        return re.sub(
            r"font-size:\s*(\d+(?:\.\d+)?)px",
            lambda m: f"font-size: {max(9, int(round(float(m.group(1)) * ratio)))}px",
            html_str,
        )

    def get_ideal_width(self) -> int:
        prev_w = self._doc.textWidth()
        self._doc.setTextWidth(-1)
        ideal = int(math.ceil(self._doc.idealWidth()))
        if prev_w > 0:
            self._doc.setTextWidth(prev_w)
        return ideal

    def hasHeightForWidth(self) -> bool:
        return True

    def heightForWidth(self, width: int) -> int:
        eff_w = width if width > 0 else (self._target_w if self._target_w > 0 else 560)
        self._doc.setDefaultFont(self.font())
        self._doc.setTextWidth(eff_w)
        doc_h = int(math.ceil(self._doc.size().height()))
        try:
            native_h = super().heightForWidth(eff_w)
        except Exception:
            native_h = 0
        base = max(doc_h, native_h, 0)
        return base + 6

    def sizeHint(self) -> QSize:
        eff_w = self._target_w if getattr(self, "_target_w", 0) > 0 else (
            self.width() if self.width() > 160 else max(240, self.get_ideal_width())
        )
        h = self.heightForWidth(eff_w)
        return QSize(eff_w, h)

class SlideToRetry(QWidget):
    triggered = Signal()

    def __init__(self, parent=None):
        super().__init__(parent)
        # Fixed 88x26 with breathing room: the old 80x24 box clipped the
        # 18px round handle top/bottom so the circle read as a square.
        self.setFixedSize(88, 26)
        layout = QHBoxLayout(self)
        layout.setContentsMargins(6, 5, 6, 5)

        self.slider = QSlider(Qt.Orientation.Horizontal)
        self.slider.setRange(0, 100)
        self.slider.setValue(0)
        self.slider.setToolTip("🔁 Slide right to regenerate response")
        self.slider.setStyleSheet("""
            QSlider::groove:horizontal {
                background: rgba(147, 51, 234, 0.22);
                height: 10px;
                border-radius: 5px;
                border: 1px solid rgba(192, 132, 252, 0.35);
            }
            QSlider::sub-page:horizontal {
                background: qlineargradient(x1:0, y1:0, x2:1, y2:0,
                    stop:0 rgba(147,51,234,0.3), stop:1 rgba(192,132,252,0.85));
                border-radius: 5px;
            }
            QSlider::handle:horizontal {
                background: #C084FC;
                width: 14px;
                margin: -2px 0;
                border-radius: 7px;
                border: 2px solid #FFFFFF;
            }
            QSlider::handle:horizontal:pressed {
                background: #E9D5FF;
            }
        """)
        self.slider.sliderReleased.connect(self._on_released)
        layout.addWidget(self.slider)

    def _on_released(self):
        if self.slider.value() >= 80:
            self.triggered.emit()
        self.slider.setValue(0)

class CodeBlockCard(QFrame):
    def __init__(self, lang: str, code_text: str, parent=None):
        super().__init__(parent)
        self.code_text = code_text
        self.lang = lang.lower() if lang else ""
        self.is_markdown = self.lang in ("md", "markdown")
        lines = (code_text or "").count("\n") + 1
        self.show_preview = False  # False = raw code, True = rendered preview
        self.setObjectName("CodeBlockCard")
        self.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Fixed)
        self.setStyleSheet("""
            QFrame#CodeBlockCard {
                background: rgba(12, 9, 22, 0.94);
                border: 1.5px solid #9333EA;
                border-radius: 10px;
            }
            QLabel { border: none; background: transparent; }
        """)
        layout = QVBoxLayout(self)
        layout.setContentsMargins(0, 0, 0, 0)
        layout.setSpacing(0)

        hdr = QFrame()
        hdr.setStyleSheet("""
            background: rgba(147, 51, 234, 0.25);
            border-bottom: 1px solid #9333EA;
            border-top-left-radius: 9px;
            border-top-right-radius: 9px;
        """)
        hdr_l = QHBoxLayout(hdr)
        hdr_l.setContentsMargins(12, 5, 12, 5)

        lbl_lang = QLabel(f"⚡ {lang.upper() if lang else 'CODE'}")
        lbl_lang.setStyleSheet("color: #C084FC; font-weight: bold; font-size: 11px; border: none; background: transparent;")
        hdr_l.addWidget(lbl_lang)
        hdr_l.addStretch()

        # Preview/Raw toggle button (only for markdown)
        if self.is_markdown:
            self.btn_toggle = QPushButton("👁 Preview")
            self.btn_toggle.setCursor(Qt.CursorShape.PointingHandCursor)
            self.btn_toggle.setToolTip("Toggle between raw markdown and rendered preview")
            self.btn_toggle.setStyleSheet("""
                QPushButton {
                    background: rgba(138, 43, 226, 0.3);
                    color: #E9D5FF;
                    border: 1px solid #9333EA;
                    border-radius: 5px;
                    padding: 2px 10px;
                    font-size: 10px;
                    font-weight: bold;
                }
                QPushButton:hover { background: #9333EA; color: #FFFFFF; }
            """)
            self.btn_toggle.clicked.connect(self._toggle_preview)
            hdr_l.addWidget(self.btn_toggle)

        # Run button for runnable scripts (bash, python, shell, etc.)
        self.is_runnable = self.lang in ("bash", "sh", "zsh", "python", "py", "cmd", "powershell", "exec", "terminal") or (not self.is_markdown and bool(code_text.strip()))
        if self.is_runnable:
            self.btn_run = QPushButton("▶ Run")
            self.btn_run.setCursor(Qt.CursorShape.PointingHandCursor)
            self.btn_run.setToolTip("Execute code block in local terminal environment")
            self.btn_run.setStyleSheet("""
                QPushButton {
                    background: qlineargradient(x1:0, y1:0, x2:1, y2:1, stop:0 #10B981, stop:1 #059669);
                    color: #FFFFFF;
                    border: 1px solid #34D399;
                    border-radius: 5px;
                    padding: 2px 10px;
                    font-size: 10px;
                    font-weight: bold;
                }
                QPushButton:hover { background: #059669; color: #FFFFFF; }
            """)
            self.btn_run.clicked.connect(self._run_code_block)
            hdr_l.addWidget(self.btn_run)

        # 9-line shrink toggle button
        self._is_shrunk = lines > 9
        if lines > 9:
            self.btn_shrink = QPushButton("↕ 9 Lines" if not self._is_shrunk else "↕ Expand")
            self.btn_shrink.setCursor(Qt.CursorShape.PointingHandCursor)
            self.btn_shrink.setStyleSheet("""
                QPushButton {
                    background: rgba(255, 255, 255, 0.08);
                    color: #DDD6FE;
                    border-radius: 5px;
                    padding: 2px 8px;
                    font-size: 10px;
                    border: none;
                }
                QPushButton:hover { background: #7C3AED; color: #FFFFFF; }
            """)
            self.btn_shrink.clicked.connect(self._toggle_shrink)
            hdr_l.addWidget(self.btn_shrink)

        self.btn_copy = QPushButton("📋 Copy")
        self.btn_copy.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_copy.setStyleSheet("""
            QPushButton {
                background: rgba(255, 255, 255, 0.12);
                color: #F8F4FF;
                border-radius: 5px;
                padding: 2px 10px;
                font-size: 10px;
                font-weight: bold;
                border: none;
            }
            QPushButton:hover { background: #9333EA; color: #FFFFFF; }
        """)
        self.btn_copy.clicked.connect(self._copy_code)
        hdr_l.addWidget(self.btn_copy)
        layout.addWidget(hdr)

        # Stack widget to switch between raw editor and preview
        self.stack = QStackedWidget()
        self.stack.setStyleSheet("background: transparent; border: none;")
        
        # Raw code editor
        self.editor = QTextEdit()
        self.editor.setPlainText(code_text.strip())
        self.editor.setReadOnly(True)
        self.editor.setLineWrapMode(QTextEdit.LineWrapMode.WidgetWidth)
        self.editor.setFont(QFont("Consolas", 10))
        self.editor.setStyleSheet("background: transparent; border: none; color: #4ADE80; padding: 10px;")
        self._full_h = max(50, lines * 20 + 24)
        editor_h = 204 if self._is_shrunk else min(340, self._full_h)
        self.editor.setFixedHeight(editor_h)
        self.stack.addWidget(self.editor)

        # Preview widget (for markdown)
        if self.is_markdown:
            self.preview = QTextBrowser()
            self.preview.setOpenExternalLinks(True)
            self.preview.setStyleSheet("background: transparent; border: none; color: #F8F4FF; padding: 10px; font-size: 13px;")
            self.preview.setFont(QFont("Segoe UI", 10))
            self.stack.addWidget(self.preview)

        layout.addWidget(self.stack)

        # Attach smooth vertical resizer grip at bottom
        self.resizer = CodeBlockResizer(self.editor, self)
        layout.addWidget(self.resizer)

        self.card_h = 34 + editor_h + 10
        self._recalc_card_height()
        self._update_preview()

    def _recalc_card_height(self):
        """Calculate exact total height of header + editor/preview + resizer + console_frame."""
        hdr_h = 34
        if self.show_preview and hasattr(self, "preview"):
            body_h = self.preview.height()
        else:
            body_h = self.editor.height()
        resizer_h = self.resizer.height() if hasattr(self, "resizer") and not self.resizer.isHidden() else 10
        console_h = 0
        if hasattr(self, "console_frame") and self.console_frame is not None and not self.console_frame.isHidden():
            console_h = self.console_frame.height() + 8
        self.card_h = hdr_h + body_h + resizer_h + console_h + 4
        self.setFixedHeight(self.card_h)
        self.updateGeometry()
        p = self.parentWidget()
        while p is not None:
            if hasattr(p, "update_dynamic_width") and hasattr(p, "max_allowed_w"):
                try:
                    p.update_dynamic_width(p.max_allowed_w)
                except Exception:
                    pass
            if hasattr(p, "update_all_bubble_geometries"):
                try:
                    p.update_all_bubble_geometries()
                except Exception:
                    pass
                break
            p = p.parentWidget()

    def _toggle_shrink(self):
        self._is_shrunk = not self._is_shrunk
        if self._is_shrunk:
            self.editor.setFixedHeight(204)
            if hasattr(self, "btn_shrink"):
                self.btn_shrink.setText("↕ Expand")
        else:
            self.editor.setFixedHeight(self._full_h)
            if hasattr(self, "btn_shrink"):
                self.btn_shrink.setText("↕ 9 Lines")
        self._recalc_card_height()

    def _update_preview(self):
        if self.is_markdown and hasattr(self, "preview"):
            html_content = format_cel_markdown(self.code_text)
            styled_html = f"""
            <div style="font-family: 'Segoe UI', system-ui, sans-serif; line-height: 1.6;">
                {html_content}
            </div>
            """
            self.preview.setHtml(styled_html)

    def _toggle_preview(self):
        self.show_preview = not self.show_preview
        if self.show_preview:
            self.btn_toggle.setText("📝 Raw")
            self.stack.setCurrentIndex(1)
            self.preview.document().setTextWidth(max(240, self.width() - 20))
            preview_h = int(min(500, max(100, self.preview.document().size().height() + 20)))
            self.preview.setFixedHeight(preview_h)
        else:
            self.btn_toggle.setText("👁 Preview")
            self.stack.setCurrentIndex(0)
            lines = self.code_text.count("\n") + 1
            editor_h = min(340, max(50, lines * 20 + 24))
            self.editor.setFixedHeight(editor_h)
        self._recalc_card_height()

    def sizeHint(self) -> QSize:
        return QSize(self.width() if self.width() > 0 else 420, getattr(self, "card_h", 120))

    def _copy_code(self):
        play_ui_sound("pop", 0.48)
        QApplication.clipboard().setText(self.code_text)
        self.btn_copy.setText("✓ Copied!")
        QTimer.singleShot(1800, self._reset_copy_button)

    def _reset_copy_button(self):
        self.btn_copy.setText("📋 Copy")

    def _close_console(self):
        if hasattr(self, "console_frame") and self.console_frame is not None:
            self.console_frame.setVisible(False)
            self._recalc_card_height()

    def _run_code_block(self):
        """Execute the code block in local environment and expand the card cleanly!"""
        if not hasattr(self, "console_frame") or self.console_frame is None:
            self.console_frame = QFrame(self)
            self.console_frame.setObjectName("CodeConsoleFrame")
            self.console_frame.setStyleSheet("""
                QFrame#CodeConsoleFrame {
                    background: rgba(6, 4, 14, 0.92);
                    border-top: 1.5px solid #9333EA;
                    border-bottom-left-radius: 9px;
                    border-bottom-right-radius: 9px;
                    margin: 0px;
                }
            """)
            cf_layout = QVBoxLayout(self.console_frame)
            cf_layout.setContentsMargins(10, 6, 10, 8)
            cf_layout.setSpacing(4)

            c_hdr = QHBoxLayout()
            c_hdr.setContentsMargins(0, 0, 0, 0)
            c_lbl = QLabel("<b>💻 Terminal Output</b>")
            c_lbl.setStyleSheet("color: #38BDF8; font-size: 11px; border: none; background: transparent;")
            c_hdr.addWidget(c_lbl)
            c_hdr.addStretch()

            self.btn_copy_out = QPushButton("📋 Copy Output")
            self.btn_copy_out.setCursor(Qt.CursorShape.PointingHandCursor)
            self.btn_copy_out.setStyleSheet(
                "QPushButton { background: rgba(255,255,255,0.10); color: #E2E8F0; border-radius: 4px; "
                "padding: 2px 8px; font-size: 10px; font-weight: bold; border: none; } "
                "QPushButton:hover { background: #9333EA; color: #FFFFFF; }"
            )
            self.btn_copy_out.clicked.connect(
                lambda: (QApplication.clipboard().setText(self.console_out.toPlainText()), self.btn_copy_out.setText("✓ Copied!"))
            )
            c_hdr.addWidget(self.btn_copy_out)

            btn_close_con = QPushButton("✕")
            btn_close_con.setCursor(Qt.CursorShape.PointingHandCursor)
            btn_close_con.setFixedSize(20, 20)
            btn_close_con.setToolTip("Hide terminal output")
            btn_close_con.setStyleSheet(
                "QPushButton { background: transparent; color: #94A3B8; border: none; font-size: 11px; font-weight: bold; } "
                "QPushButton:hover { color: #F87171; }"
            )
            btn_close_con.clicked.connect(self._close_console)
            c_hdr.addWidget(btn_close_con)
            cf_layout.addLayout(c_hdr)

            self.console_out = QTextEdit(self.console_frame)
            self.console_out.setReadOnly(True)
            self.console_out.setFont(QFont("Consolas", 9))
            self.console_out.setStyleSheet(
                "QTextEdit { background: rgba(0, 0, 0, 0.45); color: #4ADE80; "
                "border: 1px solid rgba(147, 51, 234, 0.28); border-radius: 6px; padding: 6px; }"
            )
            self.console_out.setFixedHeight(68)
            cf_layout.addWidget(self.console_out)
            self.layout().addWidget(self.console_frame)

        self.console_out.setPlainText("⏳ Executing script in local environment...")
        self.console_out.setFixedHeight(58)
        self.console_frame.setFixedHeight(32 + 58 + 14)
        self.console_frame.setVisible(True)
        self.console_frame.show()
        play_ui_sound("send", 0.45)
        self.btn_run.setEnabled(False)
        self.btn_run.setText("⏳ Running...")
        self._recalc_card_height()

        class ExecWorker(QThread):
            output_ready = Signal(str, int)
            def __init__(self, code, lang):
                super().__init__()
                self.code = code
                self.lang = lang
            def run(self):
                try:
                    if self.lang in ("python", "py"):
                        py_bin = resolve_python_executable() if "resolve_python_executable" in globals() else sys.executable
                        cmd = [py_bin, "-c", self.code]
                    else:
                        cmd = ["bash", "-c", self.code]
                    res = subprocess.run(cmd, shell=False, capture_output=True, text=True, timeout=30, cwd=os.getcwd())
                    out = res.stdout
                    if res.stderr:
                        out += f"\nSTDERR:\n{res.stderr}"
                    self.output_ready.emit(out.strip() or "(no output)", res.returncode)
                except subprocess.TimeoutExpired:
                    self.output_ready.emit("Error: Execution timed out after 30s", 1)
                except Exception as e:
                    self.output_ready.emit(f"Error: {e}", 1)

        def _on_done(output, code):
            play_ui_sound("recv" if code == 0 else "pop", 0.48)
            self.btn_run.setEnabled(True)
            self.btn_run.setText("▶ Run")
            if code == 0:
                full_out = f"{output}\n\n✓ Exit code: 0"
                self.console_out.setStyleSheet(
                    "QTextEdit { background: rgba(0, 0, 0, 0.45); color: #4ADE80; "
                    "border: 1px solid rgba(74, 222, 128, 0.35); border-radius: 6px; padding: 6px; }"
                )
            else:
                full_out = f"{output}\n\n⚠️ Exit code: {code}"
                self.console_out.setStyleSheet(
                    "QTextEdit { background: rgba(0, 0, 0, 0.45); color: #F87171; "
                    "border: 1px solid rgba(248, 113, 113, 0.45); border-radius: 6px; padding: 6px; }"
                )
            self.console_out.setPlainText(full_out)
            out_lines = max(2, full_out.count("\n") + 1)
            out_h = min(220, max(62, out_lines * 18 + 18))
            self.console_out.setFixedHeight(out_h)
            self.console_frame.setFixedHeight(32 + out_h + 14)
            self._recalc_card_height()

            top_win = self.window()
            if top_win is not None:
                if hasattr(top_win, "record_code_run_output"):
                    try:
                        top_win.record_code_run_output(self.lang, self.code_text, output, code)
                    except Exception:
                        pass
                if hasattr(top_win, "update_all_bubble_geometries"):
                    top_win.update_all_bubble_geometries()

        self._exec_thread = ExecWorker(self.code_text, self.lang)
        self._exec_thread.output_ready.connect(_on_done)
        self._exec_thread.finished.connect(self._exec_thread.deleteLater)
        self._exec_thread.start()

class ThoughtAccordionCard(QFrame):
    """Collapsible Antigravity-style Thinking Process Card."""
    def __init__(self, thoughts_text: str = "", parent=None):
        super().__init__(parent)
        self.full_thoughts = thoughts_text
        self.is_expanded = False
        
        self.setStyleSheet("""
            QFrame {
                background: rgba(20, 14, 38, 0.7);
                border: 1px solid rgba(168, 85, 247, 0.35);
                border-radius: 8px;
                margin-top: 4px;
                margin-bottom: 4px;
            }
        """)
        
        layout = QVBoxLayout(self)
        layout.setContentsMargins(10, 6, 10, 6)
        layout.setSpacing(4)
        
        # Header bar with toggle
        hdr = QHBoxLayout()
        hdr.setContentsMargins(0, 0, 0, 0)
        
        self.lbl_title = QLabel("🧠 Thought Process & Agent Reasoning")
        self.lbl_title.setStyleSheet("color: #C084FC; font-size: 11px; font-weight: bold; border: none; background: transparent;")
        hdr.addWidget(self.lbl_title)
        hdr.addStretch()
        
        self.btn_toggle = QPushButton("▼ Expand Thinking")
        self.btn_toggle.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_toggle.setStyleSheet("""
            QPushButton {
                background: rgba(147, 51, 234, 0.2);
                color: #E9D5FF;
                border: 1px solid rgba(192, 132, 252, 0.3);
                border-radius: 4px;
                padding: 2px 8px;
                font-size: 10px;
                font-weight: bold;
            }
            QPushButton:hover { background: rgba(147, 51, 234, 0.5); color: #FFFFFF; }
        """)
        self.btn_toggle.clicked.connect(self.toggle_expanded)
        hdr.addWidget(self.btn_toggle)
        
        layout.addLayout(hdr)
        
        # Collapsible Text Area with smart auto-height (no scrollbars unless 550px+ long)
        self.edit_thoughts = QTextEdit()
        self.edit_thoughts.setReadOnly(True)
        self.edit_thoughts.setFont(QFont("Consolas", 9))
        self.edit_thoughts.setVerticalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAsNeeded)
        self.edit_thoughts.setHorizontalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAlwaysOff)
        self.edit_thoughts.setStyleSheet("""
            QTextEdit {
                background: rgba(10, 6, 20, 0.85);
                color: #A7F3D0;
                border: 1px solid rgba(147, 51, 234, 0.2);
                border-radius: 6px;
                padding: 6px;
            }
        """)
        self.edit_thoughts.setVisible(False)
        self.edit_thoughts.setPlainText(self.full_thoughts)
        layout.addWidget(self.edit_thoughts)

    def _calc_target_height(self) -> int:
        self.edit_thoughts.document().setTextWidth(max(200, self.width() - 30))
        doc_h = self.edit_thoughts.document().size().height()
        lines = self.full_thoughts.count("\n") + 1
        est_h = lines * 20 + 20
        h = max(est_h, int(doc_h) + 16)
        return min(550, max(44, h))

    def set_thoughts(self, text: str):
        self.full_thoughts = text
        self.edit_thoughts.setPlainText(text)
        if self.is_expanded:
            self.edit_thoughts.setFixedHeight(self._calc_target_height())
            self.updateGeometry()

    def toggle_expanded(self):
        self.is_expanded = not self.is_expanded
        self.edit_thoughts.setVisible(self.is_expanded)
        if self.is_expanded:
            self.btn_toggle.setText("▲ Collapse Thinking")
            self.edit_thoughts.setFixedHeight(self._calc_target_height())
        else:
            self.btn_toggle.setText("▼ Expand Thinking")
            
        if self.parent() and hasattr(self.parent(), "updateGeometry"):
            self.parent().updateGeometry()
            if hasattr(self.parent(), "chat_app") and self.parent().chat_app:
                self.parent().chat_app.update_all_bubble_geometries()


class CodeBlockResizer(QFrame):
    """Interactive bottom grip handle to smoothly resize code blocks vertically."""
    def __init__(self, target_widget, parent=None):
        super().__init__(parent)
        self.target = target_widget
        self.setFixedHeight(10)
        self.setCursor(Qt.CursorShape.SizeVerCursor)
        self.setToolTip("Drag vertically to resize code block")
        self._dragging = False
        self._start_y = 0
        self._start_h = 0
        self.setStyleSheet("""
            QFrame {
                background: rgba(147, 51, 234, 0.18);
                border-bottom-left-radius: 9px;
                border-bottom-right-radius: 9px;
                border-top: 1px solid rgba(168, 85, 247, 0.25);
            }
            QFrame:hover {
                background: rgba(168, 85, 247, 0.45);
            }
        """)

    def mousePressEvent(self, event):
        if event.button() == Qt.MouseButton.LeftButton:
            self._dragging = True
            self._start_y = event.globalPosition().y()
            self._start_h = self.target.height()
            event.accept()

    def mouseMoveEvent(self, event):
        if self._dragging:
            delta = int(event.globalPosition().y() - self._start_y)
            new_h = max(60, min(900, self._start_h + delta))
            self.target.setFixedHeight(new_h)
            if hasattr(self.parent(), "_recalc_card_height"):
                self.parent()._recalc_card_height()
            elif hasattr(self.parent(), "card_h"):
                self.parent().card_h = new_h + 34 + 10
                self.parent().updateGeometry()
            top_p = self.window()
            if hasattr(top_p, "update_all_bubble_geometries"):
                top_p.update_all_bubble_geometries()
            event.accept()

    def mouseReleaseEvent(self, event):
        self._dragging = False
        event.accept()


class AntigravityAgentWorkflow(QFrame):
    """Antigravity/Codex-style sleek collapsible Agent Workflow Tray with individual subtask dropdowns."""
    def __init__(self, tool_items: list, parent=None):
        super().__init__(parent)
        self.tool_items = tool_items  # list of tuples: (tool_name, args, status, result_text)
        self.is_expanded = True
        
        self.setStyleSheet("""
            QFrame {
                background: qlineargradient(x1:0, y1:0, x2:1, y2:0, stop:0 rgba(14, 11, 28, 0.95), stop:1 rgba(8, 6, 18, 0.95));
                border: 1.5px solid #06B6D4;
                border-radius: 12px;
                margin-top: 4px;
                margin-bottom: 6px;
            }
        """)
        
        self.root_layout = QVBoxLayout(self)
        self.root_layout.setContentsMargins(12, 8, 12, 8)
        self.root_layout.setSpacing(6)
        
        # Summary Header Bar (Antigravity style)
        hdr = QHBoxLayout()
        hdr.setContentsMargins(0, 0, 0, 0)
        hdr.setSpacing(8)
        
        icon_lbl = QLabel("⚡")
        icon_lbl.setStyleSheet("font-size: 15px; border: none; background: transparent; color: #22D3EE;")
        hdr.addWidget(icon_lbl)
        
        count = len(tool_items)
        tool_names = list(dict.fromkeys([t[0] for t in tool_items]))
        tool_summary_str = ", ".join(tool_names[:3]) + (f" +{len(tool_names)-3}" if len(tool_names) > 3 else "")
        
        self.title_lbl = QLabel(f"<b>Agent Execution:</b> <span style='color: #22D3EE;'>{count} action{'s' if count != 1 else ''} ({tool_summary_str})</span>")
        self.title_lbl.setStyleSheet("font-size: 12px; color: #F0FDF4; border: none; background: transparent;")
        hdr.addWidget(self.title_lbl)
        hdr.addStretch()
        
        badge = QLabel("✓ Completed" if all("error" not in t[3].lower()[:40] for t in tool_items) else "⚠️ Attention")
        badge_col = "#4ADE80" if "Completed" in badge.text() else "#F87171"
        badge.setStyleSheet(f"color: {badge_col}; font-size: 10px; font-weight: bold; border: none; background: transparent;")
        hdr.addWidget(badge)
        
        self.btn_toggle_all = QPushButton("▼ Collapse Tasks" if self.is_expanded else "▶ View Tasks")
        self.btn_toggle_all.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_toggle_all.setStyleSheet("""
            QPushButton {
                background: rgba(6, 182, 212, 0.18);
                color: #22D3EE; border: 1px solid #06B6D4;
                border-radius: 6px; padding: 3px 10px; font-size: 10px; font-weight: bold;
            }
            QPushButton:hover { background: #06B6D4; color: #000000; }
        """)
        self.btn_toggle_all.clicked.connect(self.toggle_all)
        hdr.addWidget(self.btn_toggle_all)
        
        self.root_layout.addLayout(hdr)
        
        # Subtasks container
        self.tasks_container = QWidget()
        self.tasks_layout = QVBoxLayout(self.tasks_container)
        self.tasks_layout.setContentsMargins(4, 4, 4, 4)
        self.tasks_layout.setSpacing(6)
        
        # Use Claude Code-style widgets for edits (with diff) and reads/greps
        for idx, item in enumerate(tool_items):
            if len(item) >= 5:
                t_name, t_args, t_status, t_res, t_diff = item[0], item[1], item[2], item[3], item[4]
            else:
                t_name, t_args, t_status, t_res = item
                t_diff = None
            if (t_name in ("replace_file_content", "file_write", "write_file") and t_diff) or t_name in ("file_read", "file_list", "grep_search", "web_search"):
                step_card = make_agent_tool_widget(t_name, t_args, result=t_res, parent=self, diff=t_diff)
                step_card.set_result(t_res, is_error=(t_status == "failed"), diff=t_diff)
            else:
                step_card = self._build_step_card(idx + 1, t_name, t_args, t_status, t_res)
            self.tasks_layout.addWidget(step_card)
            
        self.root_layout.addWidget(self.tasks_container)

    def hasHeightForWidth(self) -> bool:
        return True

    def heightForWidth(self, w: int) -> int:
        lay = self.layout()
        if lay is not None:
            try:
                return lay.totalHeightForWidth(w)
            except Exception:
                pass
        return super().heightForWidth(w)

    def sizeHint(self) -> QSize:
        lay = self.layout()
        if lay is not None:
            return lay.sizeHint()
        return super().sizeHint()

    def _build_step_card(self, step_num: int, tool_name: str, args: dict, status: str, result_text: str):
        card = QFrame()
        card.setStyleSheet("""
            QFrame {
                background: rgba(0, 0, 0, 0.45);
                border: 1px solid rgba(255, 255, 255, 0.08);
                border-radius: 8px;
            }
        """)
        c_layout = QVBoxLayout(card)
        c_layout.setContentsMargins(10, 6, 10, 6)
        c_layout.setSpacing(4)
        
        # Action chip header
        s_hdr = QHBoxLayout()
        s_hdr.setContentsMargins(0, 0, 0, 0)
        
        # Friendly action description
        if tool_name == "shell_exec":
            cmd = args.get("command", "") if isinstance(args, dict) else str(args)
            desc = f"Ran command: <code style='color: #67E8F9;'>{cmd[:65]}{'...' if len(cmd) > 65 else ''}</code>"
        elif tool_name in ("file_read", "read_file"):
            fpath = args.get("path", "") if isinstance(args, dict) else str(args)
            desc = f"Explored file: <code style='color: #67E8F9;'>{fpath[:65]}</code>"
        elif tool_name in ("file_write", "write_file"):
            fpath = args.get("path", "") if isinstance(args, dict) else str(args)
            desc = f"Wrote file: <code style='color: #67E8F9;'>{fpath[:65]}</code>"
        elif tool_name in ("file_list", "list_files"):
            desc = "Scanned directory tree"
        elif tool_name == "web_search":
            q = args.get("query", "") if isinstance(args, dict) else str(args)
            desc = f"Searched web: <span style='color: #67E8F9;'>\"{q[:50]}\"</span>"
        else:
            desc = f"Action: <span style='color: #67E8F9;'>{tool_name}</span>"
            
        lbl_step = QLabel(f"<span style='color: #94A3B8; font-size: 10px;'>#{step_num}</span>  {desc}")
        lbl_step.setStyleSheet("font-size: 11px; color: #E2E8F0; border: none; background: transparent;")
        s_hdr.addWidget(lbl_step, stretch=1)
        
        btn_details = QPushButton("› Details")
        btn_details.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_details.setStyleSheet("""
            QPushButton {
                background: transparent; color: #94A3B8; border: none; font-size: 10px; font-weight: bold;
            }
            QPushButton:hover { color: #22D3EE; }
        """)
        s_hdr.addWidget(btn_details)
        c_layout.addLayout(s_hdr)
        
        # Expandable result output
        detail_widget = QWidget()
        detail_widget.setVisible(False)
        d_v = QVBoxLayout(detail_widget)
        d_v.setContentsMargins(0, 4, 0, 2)
        d_v.setSpacing(4)
        
        txt_out = QTextEdit()
        txt_out.setReadOnly(True)
        txt_out.setFont(QFont("Consolas", 9))
        txt_out.setPlainText(result_text.strip() or "(empty stdout)")
        lines = result_text.count("\n") + 1
        txt_out.setFixedHeight(min(180, max(40, lines * 16 + 12)))
        txt_out.setStyleSheet("background: rgba(0,0,0,0.6); color: #4ADE80; border: 1px solid rgba(255,255,255,0.06); border-radius: 6px;")
        d_v.addWidget(txt_out)
        
        def toggle_step(w=detail_widget, b=btn_details):
            is_vis = not w.isVisible()
            w.setVisible(is_vis)
            b.setText("ˇ Hide" if is_vis else "› Details")
            top_p = self.window()
            if hasattr(top_p, "update_all_bubble_geometries"):
                top_p.update_all_bubble_geometries()
                
        btn_details.clicked.connect(toggle_step)
        c_layout.addWidget(detail_widget)
        return card

    def toggle_all(self):
        self.is_expanded = not self.is_expanded
        self.tasks_container.setVisible(self.is_expanded)
        self.btn_toggle_all.setText("▼ Collapse Tasks" if self.is_expanded else "▶ View Tasks")
        top_p = self.window()
        if hasattr(top_p, "update_all_bubble_geometries"):
            top_p.update_all_bubble_geometries()


class EditDiffCard(QFrame):
    """Claude Code-style colored unified-diff card for file edits."""

    def __init__(self, tool_name: str, args: dict, result_text: str = "", diff_text: str = "", parent=None):
        super().__init__(parent)
        self.tool_name = tool_name
        self.args = args or {}
        self.output_text = result_text or ""
        self.diff_text = diff_text or ""
        self.is_expanded = False
        self._hover = False
        self.setObjectName("EditDiffCard")
        self.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Maximum)
        self.setMinimumWidth(280)
        self.setMaximumWidth(820)
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.setStyleSheet("""
            QFrame#EditDiffCard { background: transparent; border: none; }
            QLabel { border: none; background: transparent; }
            QPushButton { border-radius: 8px; font-weight: 700; }
        """)

        path = str(self.args.get("path", "file"))
        root = QVBoxLayout(self)
        root.setContentsMargins(14, 12, 14, 12)
        root.setSpacing(8)

        # Header: ← Edit path  +N -M badge
        hdr = QHBoxLayout()
        hdr.setContentsMargins(0, 0, 0, 0)
        hdr.setSpacing(10)
        lbl_icon = QLabel("←")
        lbl_icon.setStyleSheet("font-size: 16px; font-weight: 800; color: #A78BFA; border: none; background: transparent;")
        lbl_icon.setFixedWidth(20)
        hdr.addWidget(lbl_icon)
        title = QLabel(f"<b>Edit</b> <span style='color:#67E8F9; font-family:Consolas,Menlo,monospace;'>{path}</span>")
        title.setStyleSheet("font-size: 13px; color: #E9D5FF; border: none; background: transparent;")
        title.setTextInteractionFlags(Qt.TextInteractionFlag.TextSelectableByMouse)
        hdr.addWidget(title, stretch=1)
        self.lbl_counts = QLabel("")
        self.lbl_counts.setStyleSheet(
            "QLabel { background: rgba(74,222,128,0.12); color: #4ADE80; border: 1px solid rgba(74,222,128,0.4);"
            " border-radius: 999px; padding: 2px 8px; font-size: 10px; font-weight: 800; font-family: Consolas,monospace; }"
        )
        self.lbl_counts.setFixedHeight(20)
        hdr.addWidget(self.lbl_counts)
        self.btn_toggle = QPushButton("⌄")
        self.btn_toggle.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_toggle.setFixedSize(28, 24)
        self.btn_toggle.setStyleSheet("""
            QPushButton { background: rgba(168,85,247,0.22); color:#E9D5FF; border:1px solid rgba(192,132,252,0.55);
                border-radius:8px; font-size:14px; font-weight:800; padding:0; }
            QPushButton:hover { background: rgba(168,85,247,0.55); border-color:#C084FC; }
        """)
        self.btn_toggle.clicked.connect(self.toggle_expanded)
        hdr.addWidget(self.btn_toggle)
        root.addLayout(hdr)

        # Diff body
        self.diff_frame = QFrame()
        self.diff_frame.setObjectName("EditDiffBody")
        self.diff_frame.setStyleSheet("""
            QFrame#EditDiffBody {
                background: rgba(6, 4, 14, 0.88);
                border: 1px solid rgba(168, 85, 247, 0.35);
                border-radius: 10px;
            }
        """)
        self.diff_layout = QVBoxLayout(self.diff_frame)
        self.diff_layout.setContentsMargins(0, 0, 0, 0)
        self.diff_layout.setSpacing(0)
        root.addWidget(self.diff_frame)
        self._rebuild_diff_rows()

        if self.output_text:
            self.set_result(self.output_text, is_error=("Error" in self.output_text[:40]))

    def enterEvent(self, event):
        self._hover = True
        self.update()
        super().enterEvent(event)

    def leaveEvent(self, event):
        self._hover = False
        self.update()
        super().leaveEvent(event)

    def paintEvent(self, event):
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing)
        r = self.rect().adjusted(1, 1, -1, -1)
        grad = QLinearGradient(r.left(), r.top(), r.right(), r.bottom())
        if self._hover:
            grad.setColorAt(0.0, QColor(30, 18, 60, 245))
            grad.setColorAt(1.0, QColor(14, 10, 32, 245))
        else:
            grad.setColorAt(0.0, QColor(22, 14, 46, 235))
            grad.setColorAt(1.0, QColor(10, 8, 24, 235))
        p.setBrush(grad)
        p.setPen(QPen(QColor(168, 85, 247, 140 if self._hover else 90), 1.4))
        p.drawRoundedRect(r, 14, 14)
        p.end()

    def _rebuild_diff_rows(self):
        while self.diff_layout.count():
            item = self.diff_layout.takeAt(0)
            if item.widget():
                item.widget().deleteLater()
            elif item.layout():
                sub = item.layout()
                while sub.count():
                    it = sub.takeAt(0)
                    if it.widget():
                        it.widget().deleteLater()
                del item

        if not self.diff_text.strip():
            lbl = QLabel("(no diff available)")
            lbl.setStyleSheet("font-size:11px; color:#64748B; padding:8px 12px; border:none; background:transparent;")
            self.diff_layout.addWidget(lbl)
            self.lbl_counts.setText("")
            return

        added = sum(1 for ln in self.diff_text.splitlines() if ln.startswith("+") and not ln.startswith("+++"))
        removed = sum(1 for ln in self.diff_text.splitlines() if ln.startswith("-") and not ln.startswith("---"))
        self.lbl_counts.setText(f"+{added} −{removed}")

        lines = self.diff_text.splitlines()
        MAX_ROWS = 60
        truncated = len(lines) > MAX_ROWS
        show_lines = lines[:MAX_ROWS] if truncated else lines

        old_no = new_no = 0
        in_hunk = False
        mono = "font-family:'Consolas','Menlo','Courier New',monospace;"
        for ln in show_lines:
            if ln.startswith("@@"):
                m = re.match(r"@@ -(\d+)(?:,\d+)? \+(\d+)(?:,\d+)? @@", ln)
                if m:
                    old_no, new_no = int(m.group(1)), int(m.group(2))
                    in_hunk = True
                row = QLabel(ln)
                row.setStyleSheet(
                    f"{mono} font-size:10px; font-weight:700; color:#C084FC; background:rgba(88,28,135,0.35);"
                    " padding:3px 10px; border:none;"
                )
                row.setTextInteractionFlags(Qt.TextInteractionFlag.TextSelectableByMouse)
                self.diff_layout.addWidget(row)
                continue
            if ln.startswith("+++") or ln.startswith("---"):
                row = QLabel(ln)
                row.setStyleSheet(
                    f"{mono} font-size:10px; color:#94A3B8; background:rgba(15,10,30,0.9);"
                    " padding:2px 10px; border:none;"
                )
                row.setTextInteractionFlags(Qt.TextInteractionFlag.TextSelectableByMouse)
                self.diff_layout.addWidget(row)
                continue
            if not in_hunk:
                continue
            if ln.startswith("+"):
                bg, fg, gno = "rgba(74,222,128,0.14)", "#4ADE80", str(new_no)
                new_no += 1
            elif ln.startswith("-"):
                bg, fg, gno = "rgba(248,113,113,0.14)", "#F87171", str(old_no)
                old_no += 1
            else:
                bg, fg, gno = "rgba(255,255,255,0.03)", "#94A3B8", str(new_no)
                new_no += 1
                old_no += 1
            row = QLabel(ln if ln else " ")
            row.setStyleSheet(
                f"{mono} font-size:11px; color:{fg}; background:{bg};"
                " padding:1px 10px; border:none;"
            )
            row.setTextInteractionFlags(Qt.TextInteractionFlag.TextSelectableByMouse)
            self.diff_layout.addWidget(row)

        if truncated:
            more = QLabel(f"… {len(lines) - MAX_ROWS} more lines (use Copy for full diff)")
            more.setStyleSheet("font-size:10px; color:#64748B; padding:4px 10px; border:none; background:transparent;")
            self.diff_layout.addWidget(more)

    def set_result(self, result, is_error=False, diff=None):
        self.output_text = result or ""
        if diff:
            self.diff_text = diff
            self._rebuild_diff_rows()

    def toggle_expanded(self):
        # Diff body always visible (it's the whole point); toggle just scrolls/rebuilds
        self.is_expanded = not self.is_expanded
        self.btn_toggle.setText("⌃" if self.is_expanded else "⌄")
        top_p = self.window()
        if hasattr(top_p, "update_all_bubble_geometries"):
            top_p.update_all_bubble_geometries()


class ActivityLine(QFrame):
    """Slim Claude Code-style activity line for reads / greps / lists."""

    def __init__(self, tool_name: str, args: dict, result_text: str = "", parent=None):
        super().__init__(parent)
        self.tool_name = tool_name
        self.args = args or {}
        self.output_text = result_text or ""
        self.is_expanded = False
        self.setObjectName("ActivityLine")
        self.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Maximum)
        self.setMinimumWidth(240)
        self.setMaximumWidth(820)
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.setCursor(Qt.CursorShape.PointingHandCursor)
        self.setStyleSheet("""
            QFrame#ActivityLine { background: transparent; border: none; }
            QLabel { border: none; background: transparent; }
        """)

        root = QVBoxLayout(self)
        root.setContentsMargins(10, 3, 10, 3)
        root.setSpacing(2)

        summary = self._activity_summary()
        arrow = "→" if tool_name in ("file_read", "file_list", "file_write") else "✳"
        arrow_col = "#A78BFA" if tool_name == "file_read" else ("#60A5FA" if tool_name == "file_list" else "#34D399")
        lbl = QLabel(f"<span style='color:{arrow_col}; font-weight:800;'>{arrow}</span>  {summary}")
        lbl.setStyleSheet("font-size:12px; color:#CBD5E1; border:none; background:transparent; font-family:'Consolas','Menlo',monospace;")
        lbl.setTextInteractionFlags(Qt.TextInteractionFlag.TextSelectableByMouse)
        lbl.setWordWrap(True)
        root.addWidget(lbl)

        # Collapsed result (hidden until click)
        self.detail = QLabel(self.output_text or "")
        self.detail.setVisible(False)
        self.detail.setWordWrap(True)
        self.detail.setTextFormat(Qt.TextFormat.PlainText)
        self.detail.setTextInteractionFlags(
            Qt.TextInteractionFlag.TextSelectableByMouse | Qt.TextInteractionFlag.TextSelectableByKeyboard
        )
        self.detail.setStyleSheet(
            "font-size:11px; color:#94A3B8; font-family:'Consolas','Menlo',monospace;"
            " background:rgba(0,0,0,0.5); border:1px solid rgba(255,255,255,0.08);"
            " border-radius:8px; padding:6px 10px;"
        )
        root.addWidget(self.detail)

        self._lbl_summary = lbl

    def _activity_summary(self) -> str:
        a = self.args
        t = self.tool_name
        if t == "file_read":
            p = a.get("path", "?")
            s, e = a.get("start_line"), a.get("end_line")
            meta = []
            if s: meta.append(f"offset={s}")
            if e and int(e) > 0: meta.append(f"limit={int(e) - int(s or 1) + 1}")
            suffix = f" [{', '.join(meta)}]" if meta else ""
            return f"Read <span style='color:#67E8F9;'>{p}</span>{suffix}"
        if t == "grep_search":
            q = a.get("query", "")
            p = a.get("path", ".")
            res_lines = (self.output_text or "").strip().splitlines()
            n = len([x for x in res_lines if x and not x.startswith("No matches") and not x.startswith("Error") and not x.startswith("...")])
            return f"Grep <span style='color:#FBBF25;'>\"{q}\"</span> in <span style='color:#67E8F9;'>{p}</span> ({n} match{'es' if n != 1 else ''})"
        if t == "file_list":
            p = a.get("path", ".")
            return f"List <span style='color:#67E8F9;'>{p}</span>"
        if t == "web_search":
            q = a.get("query", "")
            return f"Search web <span style='color:#FBBF25;'>\"{q}\"</span>"
        return f"{t}"

    def mousePressEvent(self, event):
        self.is_expanded = not self.is_expanded
        self.detail.setVisible(self.is_expanded and bool(self.output_text))
        top_p = self.window()
        if hasattr(top_p, "update_all_bubble_geometries"):
            top_p.update_all_bubble_geometries()
        super().mousePressEvent(event)

    def set_result(self, result, is_error=False, diff=None):
        self.output_text = result or ""
        self.detail.setText(self.output_text)
        if self.is_expanded:
            self.detail.setVisible(bool(self.output_text))


EDIT_TOOLS_UI = {"replace_file_content", "file_write", "write_file"}
ACTIVITY_TOOLS_UI = {"file_read", "file_list", "grep_search", "web_search"}


def make_agent_tool_widget(tool_name, args, result="", parent=None, diff=None):
    """Factory: Claude Code-style widgets for edits/reads, glass card otherwise."""
    if tool_name in EDIT_TOOLS_UI and diff:
        return EditDiffCard(tool_name, args, result_text=result, diff_text=diff, parent=parent)
    if tool_name in ACTIVITY_TOOLS_UI:
        return ActivityLine(tool_name, args, result_text=result, parent=parent)
    return AgentToolCard(tool_name, args, result_text=result, parent=parent)


class AgentToolCard(QFrame):
    """Modern liquid-glass agent tool card - auto-height, no dead scrollbars, resizable content."""

    _ICONS = {
        "file_read": "📄", "file_write": "✏️", "file_list": "📁", "replace_file_content": "✏️",
        "code_exec": "⚡", "web_search": "🌐", "shell_exec": "💻", "grep_search": "🔍",
    }

    def __init__(self, tool_name: str, args: dict, result_text: str = "", parent=None):
        super().__init__(parent)
        self.tool_name = tool_name
        self.args = args or {}
        self.output_text = result_text or ""
        self.is_expanded = False
        self.setObjectName("AgentToolCard")

        self.icon_str = self._ICONS.get(tool_name, "🔧")
        self.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Preferred)
        self.setMinimumWidth(280)
        self.setMaximumWidth(820)
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self._hover = False

        self.setStyleSheet("""
            QFrame#AgentToolCard {
                background: transparent;
                border: none;
            }
            QLabel { border: none; background: transparent; }
            QPushButton {
                border-radius: 8px;
                font-weight: 700;
            }
        """)

        root = QVBoxLayout(self)
        root.setContentsMargins(14, 12, 14, 12)
        root.setSpacing(10)

        # ── Header ──────────────────────────────────────────────
        hdr = QHBoxLayout()
        hdr.setContentsMargins(0, 0, 0, 0)
        hdr.setSpacing(10)

        lbl_icon = QLabel(self.icon_str)
        lbl_icon.setStyleSheet("font-size: 18px; border: none; background: transparent;")
        lbl_icon.setFixedWidth(24)
        hdr.addWidget(lbl_icon)

        title_box = QVBoxLayout()
        title_box.setSpacing(2)
        lbl_title = QLabel(f"<b>{tool_name}</b>")
        lbl_title.setStyleSheet(
            "font-size: 13px; font-weight: 700; color: #E9D5FF; letter-spacing: 0.3px; "
            "border: none; background: transparent;"
        )
        title_box.addWidget(lbl_title)

        # Always-visible one-line command preview (what it actually ran)
        preview = self._command_preview()
        self.lbl_preview = QLabel(preview)
        self.lbl_preview.setStyleSheet(
            "font-size: 11px; color: #A78BFA; font-family: 'Consolas', 'Menlo', monospace; "
            "border: none; background: transparent;"
        )
        self.lbl_preview.setTextInteractionFlags(Qt.TextInteractionFlag.TextSelectableByMouse)
        self.lbl_preview.setWordWrap(True)
        self.lbl_preview.setToolTip(preview)
        title_box.addWidget(self.lbl_preview)
        hdr.addLayout(title_box, stretch=1)

        self.lbl_status = QLabel("⚡ Running")
        self.lbl_status.setStyleSheet(
            "QLabel { background: rgba(251, 191, 36, 0.16); color: #FBBF25; border: 1px solid rgba(251, 191, 36, 0.45);"
            " border-radius: 999px; padding: 3px 10px; font-size: 10px; font-weight: 800; }"
        )
        self.lbl_status.setFixedHeight(22)
        hdr.addWidget(self.lbl_status)

        self.btn_toggle = QPushButton("⌄")
        self.btn_toggle.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_toggle.setFixedSize(28, 24)
        self.btn_toggle.setToolTip("Expand / collapse full command & output")
        self.btn_toggle.setStyleSheet("""
            QPushButton {
                background: rgba(168, 85, 247, 0.22);
                color: #E9D5FF;
                border: 1px solid rgba(192, 132, 252, 0.55);
                border-radius: 8px;
                font-size: 14px;
                font-weight: 800;
                padding: 0;
            }
            QPushButton:hover { background: rgba(168, 85, 247, 0.55); border-color: #C084FC; }
            QPushButton:pressed { background: rgba(147, 51, 234, 0.75); }
        """)
        self.btn_toggle.clicked.connect(self.toggle_expanded)
        hdr.addWidget(self.btn_toggle)

        root.addLayout(hdr)

        # ── Collapsed result strip (one-liner, always visible) ──
        self.lbl_result_peek = QLabel("")
        self.lbl_result_peek.setWordWrap(True)
        self.lbl_result_peek.setTextFormat(Qt.TextFormat.PlainText)
        self.lbl_result_peek.setTextInteractionFlags(Qt.TextInteractionFlag.TextSelectableByMouse)
        self.lbl_result_peek.setStyleSheet(
            "font-size: 11px; color: #94A3B8; font-family: 'Consolas', 'Menlo', monospace; "
            "border: none; background: transparent; padding: 2px 0;"
        )
        self.lbl_result_peek.setVisible(bool(self.output_text))
        root.addWidget(self.lbl_result_peek)

        # ── Expanded details (auto-height, zero scrollbars) ─────
        self.details_frame = QFrame()
        self.details_frame.setVisible(False)
        self.details_frame.setObjectName("AgentToolDetails")
        self.details_frame.setStyleSheet("""
            QFrame#AgentToolDetails {
                background: rgba(8, 6, 16, 0.72);
                border: 1px solid rgba(168, 85, 247, 0.28);
                border-radius: 12px;
            }
        """)
        d_layout = QVBoxLayout(self.details_frame)
        d_layout.setContentsMargins(12, 10, 12, 12)
        d_layout.setSpacing(8)
        self.d_layout = d_layout

        args_str = json.dumps(self.args, indent=2) if isinstance(self.args, dict) else str(self.args)

        args_head = QHBoxLayout()
        lbl_args_head = QLabel("INPUT")
        lbl_args_head.setStyleSheet(
            "font-size: 10px; font-weight: 800; letter-spacing: 1.2px; color: #C084FC; "
            "border: none; background: transparent;"
        )
        args_head.addWidget(lbl_args_head)
        args_head.addStretch()
        btn_copy_args = QPushButton("Copy")
        btn_copy_args.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_copy_args.setStyleSheet("""
            QPushButton {
                background: rgba(255,255,255,0.08); color: #CBD5E1; border: 1px solid rgba(255,255,255,0.12);
                border-radius: 6px; padding: 2px 10px; font-size: 10px; font-weight: 700;
            }
            QPushButton:hover { background: rgba(168,85,247,0.35); color: #fff; border-color: #A855F7; }
        """)
        btn_copy_args.clicked.connect(lambda: (
            QApplication.clipboard().setText(args_str),
            btn_copy_args.setText("✓")
        ))
        args_head.addWidget(btn_copy_args)
        d_layout.addLayout(args_head)

        self.txt_args = self._make_mono_box(args_str)
        _sel_args = "QTextEdit" if isinstance(self.txt_args, QTextEdit) else "QLabel"
        self.txt_args.setStyleSheet(f"""
            {_sel_args} {{
                font-family: 'Consolas', 'Menlo', 'Courier New', monospace;
                font-size: 12px; line-height: 1.35; color: #E2E8F0;
                background: rgba(147, 51, 234, 0.10);
                border: 1px solid rgba(168, 85, 247, 0.22);
                border-radius: 8px;
                padding: 8px 10px;
            }}
        """)
        d_layout.addWidget(self.txt_args)

        out_hdr = QHBoxLayout()
        lbl_out_head = QLabel("OUTPUT")
        lbl_out_head.setStyleSheet(
            "font-size: 10px; font-weight: 800; letter-spacing: 1.2px; color: #38BDF8; "
            "border: none; background: transparent;"
        )
        out_hdr.addWidget(lbl_out_head)
        out_hdr.addStretch()
        btn_copy_out = QPushButton("Copy")
        btn_copy_out.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_copy_out.setStyleSheet("""
            QPushButton {
                background: rgba(255,255,255,0.08); color: #CBD5E1; border: 1px solid rgba(255,255,255,0.12);
                border-radius: 6px; padding: 2px 10px; font-size: 10px; font-weight: 700;
            }
            QPushButton:hover { background: rgba(56,189,248,0.30); color: #fff; border-color: #38BDF8; }
        """)
        btn_copy_out.clicked.connect(lambda: (
            QApplication.clipboard().setText(self.output_text or ""),
            btn_copy_out.setText("✓")
        ))
        out_hdr.addWidget(btn_copy_out)
        d_layout.addLayout(out_hdr)

        self.txt_out = self._make_mono_box(self.output_text or "Executing…")
        self._style_output_label(False)
        d_layout.addWidget(self.txt_out)

        root.addWidget(self.details_frame)

        # Apply initial result styling / peek
        if self.output_text:
            self.set_result(self.output_text, is_error=("Error" in self.output_text[:40]))

    @staticmethod
    def _make_mono_box(text: str):
        """QLabel for normal payloads (auto-grows); scroll-capped QTextEdit for huge ones."""
        txt = text or ""
        huge = len(txt) > 8000 or len(txt.splitlines()) > 80
        if not huge:
            box = QLabel(txt)
            box.setWordWrap(True)
            box.setTextFormat(Qt.TextFormat.PlainText)
            box.setTextInteractionFlags(
                Qt.TextInteractionFlag.TextSelectableByMouse | Qt.TextInteractionFlag.TextSelectableByKeyboard
            )
            box.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Minimum)
            return box
        box = QTextEdit()
        box.setPlainText(txt)
        box.setReadOnly(True)
        box.setLineWrapMode(QTextEdit.LineWrapMode.WidgetWidth)
        box.setHorizontalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAlwaysOff)
        box.setVerticalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAsNeeded)
        box.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Fixed)
        box.setFixedHeight(300)
        box.setMinimumHeight(80)
        return box

    @staticmethod
    def _set_box_text(box, text: str):
        if isinstance(box, QTextEdit):
            box.setPlainText(text or "")
        else:
            box.setText(text or "")

    def hasHeightForWidth(self) -> bool:
        return True

    def heightForWidth(self, w: int) -> int:
        lay = self.layout()
        if lay is not None:
            try:
                return lay.totalHeightForWidth(w)
            except Exception:
                pass
        return super().heightForWidth(w)

    def sizeHint(self) -> QSize:
        lay = self.layout()
        if lay is not None:
            return lay.sizeHint()
        return super().sizeHint()

    def enterEvent(self, event):
        self._hover = True
        self.update()
        super().enterEvent(event)

    def leaveEvent(self, event):
        self._hover = False
        self.update()
        super().leaveEvent(event)

    def paintEvent(self, event):
        """Explicit glass gradient - stylesheet backgrounds don't paint under WA_TranslucentBackground."""
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing)
        r = self.rect().adjusted(1, 1, -1, -1)
        grad = QLinearGradient(r.topLeft(), r.bottomRight())
        grad.setColorAt(0.0, QColor(28, 16, 52, 235))
        grad.setColorAt(0.55, QColor(18, 12, 36, 240))
        grad.setColorAt(1.0, QColor(12, 9, 24, 245))
        p.setBrush(grad)
        border = QColor(192, 132, 252, 217) if self._hover else QColor(168, 85, 247, 140)
        p.setPen(QPen(border, 1.5))
        p.drawRoundedRect(r, 16, 16)
        p.end()

    def _command_preview(self) -> str:
        a = self.args
        if not isinstance(a, dict) or not a:
            return str(a) if a else "(no arguments)"
        for key in ("command", "cmd", "path", "file_path", "directory", "directory_path", "query", "code"):
            if key in a:
                val = str(a[key]).replace("\n", " ").strip()
                return f"{key}: {val}" if key != "command" else val
        try:
            compact = json.dumps(a, separators=(",", ": "))
        except Exception:
            compact = str(a)
        return compact.replace("\n", " ")

    def _style_output_label(self, is_error: bool):
        color = "#F87171" if is_error else "#4ADE80"
        sel = "QTextEdit" if isinstance(self.txt_out, QTextEdit) else "QLabel"
        self.txt_out.setStyleSheet(f"""
            {sel} {{
                font-family: 'Consolas', 'Menlo', 'Courier New', monospace;
                font-size: 12px; line-height: 1.35; color: {color};
                background: {'rgba(239, 68, 68, 0.08)' if is_error else 'rgba(74, 222, 128, 0.07)'};
                border: 1px solid {'rgba(239, 68, 68, 0.28)' if is_error else 'rgba(74, 222, 128, 0.25)'};
                border-radius: 8px;
                padding: 8px 10px;
            }}
        """)

    def _set_peek(self, result_text: str):
        line = " ".join((result_text or "").split())
        if not line:
            self.lbl_result_peek.setVisible(False)
            return
        max_n = 160
        peek = line if len(line) <= max_n else line[:max_n] + "…"
        self.lbl_result_peek.setText(peek)
        self.lbl_result_peek.setToolTip(line)
        self.lbl_result_peek.setVisible(not self.is_expanded)

    def set_result(self, result_text: str, is_error: bool = False, diff: str = None):
        self.output_text = result_text or ""
        failed = is_error or "Error" in self.output_text[:40] or "failed" in self.output_text[:20].lower()

        if failed:
            self.lbl_status.setText("✗ Failed")
            self.lbl_status.setStyleSheet(
                "QLabel { background: rgba(239, 68, 68, 0.16); color: #F87171; border: 1px solid rgba(239, 68, 68, 0.5);"
                " border-radius: 999px; padding: 3px 10px; font-size: 10px; font-weight: 800; }"
            )
        else:
            self.lbl_status.setText("✓ Done")
            self.lbl_status.setStyleSheet(
                "QLabel { background: rgba(74, 222, 128, 0.14); color: #4ADE80; border: 1px solid rgba(74, 222, 128, 0.48);"
                " border-radius: 999px; padding: 3px 10px; font-size: 10px; font-weight: 800; }"
            )

        # Swap label -> scroll-capped QTextEdit when payload crosses the huge threshold
        if (not isinstance(self.txt_out, QTextEdit)
                and (len(self.output_text) > 8000 or len(self.output_text.splitlines()) > 80)):
            self.d_layout.removeWidget(self.txt_out)
            self.txt_out.deleteLater()
            self.txt_out = self._make_mono_box(self.output_text)
            self._style_output_label(failed)
            self.d_layout.addWidget(self.txt_out)
        else:
            self._set_box_text(self.txt_out, self.output_text or " - ")
            self._style_output_label(failed)
        self._set_peek(self.output_text)

        # Grow to fit full content - no fixed height, no scrollbars
        if not isinstance(self.txt_out, QTextEdit):
            self.txt_out.adjustSize()
        self.details_frame.adjustSize()
        self.updateGeometry()
        parent = self.parent()
        if parent is not None and hasattr(parent, "updateGeometry"):
            parent.updateGeometry()
            chat_app = getattr(parent, "chat_app", None)
            if chat_app is not None and hasattr(chat_app, "update_all_bubble_geometries"):
                chat_app.update_all_bubble_geometries()

    def toggle_expanded(self):
        self.is_expanded = not self.is_expanded
        self.details_frame.setVisible(self.is_expanded)
        self.btn_toggle.setText("⌃" if self.is_expanded else "⌄")
        self.lbl_result_peek.setVisible(not self.is_expanded and bool(self.output_text))
        if self.is_expanded:
            for lbl in (self.txt_args, self.txt_out):
                if isinstance(lbl, QLabel):
                    lbl.setMinimumHeight(0)
                    lbl.setMaximumHeight(16777215)
                lbl.updateGeometry()
            self.details_frame.adjustSize()
        else:
            self.details_frame.adjustSize()
        self.adjustSize()
        self.updateGeometry()
        p = self.parentWidget()
        while p is not None:
            if hasattr(p, "update_all_bubble_geometries"):
                p.update_all_bubble_geometries()
                break
            if hasattr(p, "chat_layout"):
                p.update_all_bubble_geometries()
                break
            p = p.parentWidget()


class _ThinkingDotsCanvas(QWidget):
    """Fixed-width custom canvas painting 100 | 010 | 001 | 010 (1=star, 0=circle).

    Because each slot is painted at a locked pixel X-center (13, 34, 55)
    inside a fixed 68x24 rect, Qt never recalculates layout geometry and
    the thinking card NEVER jumps!
    """
    FRAMES = (
        (1, 0, 0),
        (0, 1, 0),
        (0, 0, 1),
        (0, 1, 0),
    )

    def __init__(self, parent=None):
        super().__init__(parent)
        self.setFixedSize(68, 24)
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self._frame_idx = 0

    def advance(self) -> tuple[int, int, int]:
        self._frame_idx = (self._frame_idx + 1) % len(self.FRAMES)
        self.update()
        return self.FRAMES[self._frame_idx]

    @staticmethod
    def _star_path(cx: float, cy: float, r_outer: float, r_inner: float) -> QPainterPath:
        path = QPainterPath()
        pts = 5
        for i in range(pts * 2):
            r = r_outer if i % 2 == 0 else r_inner
            angle = -math.pi / 2.0 + i * (math.pi / pts)
            x = cx + math.cos(angle) * r
            y = cy + math.sin(angle) * r
            if i == 0:
                path.moveTo(x, y)
            else:
                path.lineTo(x, y)
        path.closeSubpath()
        return path

    def paintEvent(self, event) -> None:
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        bits = self.FRAMES[self._frame_idx]
        cy = self.height() / 2.0
        for slot_i, bit in enumerate(bits):
            cx = 13.0 + slot_i * 21.0
            if bit == 1:
                # 1 = glowing star
                glow = QRadialGradient(QPointF(cx, cy), 9.5)
                glow.setColorAt(0.0, QColor(232, 121, 249, 135))
                glow.setColorAt(1.0, QColor(168, 85, 247, 0))
                p.setPen(Qt.PenStyle.NoPen)
                p.setBrush(QBrush(glow))
                p.drawEllipse(QPointF(cx, cy), 9.5, 9.5)
                star = self._star_path(cx, cy, 6.8, 3.0)
                p.setPen(QPen(QColor("#F5D0FE"), 1.1))
                p.setBrush(QBrush(QColor("#E879F9")))
                p.drawPath(star)
            else:
                # 0 = crisp circle ring
                p.setBrush(QBrush(QColor(147, 51, 234, 35)))
                p.setPen(QPen(QColor(192, 132, 252, 165), 1.6))
                p.drawEllipse(QPointF(cx, cy), 4.6, 4.6)
        p.end()


class ThinkingCard(QFrame):
    def __init__(self, provider: str = "", model_name: str = "", parent=None):
        super().__init__(parent)
        self.setStyleSheet("""
            QFrame {
                background: qlineargradient(x1:0, y1:0, x2:1, y2:0, stop:0 rgba(32, 18, 52, 0.94), stop:1 rgba(18, 12, 34, 0.94));
                border: 1.5px solid #A855F7;
                border-radius: 12px;
            }
        """)
        layout = QHBoxLayout(self)
        layout.setContentsMargins(14, 8, 14, 8)
        layout.setSpacing(10)

        self.spinner = QLabel("✦")
        self.spinner.setFixedWidth(22)
        self.spinner.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self.spinner.setStyleSheet("font-size: 18px; border: none; background: transparent;")
        layout.addWidget(self.spinner)

        init_msg = "Cel is analyzing request & context..."
        if provider and model_name:
            init_msg = f"Connecting to {provider} ({model_name})..."
        elif provider:
            init_msg = f"Connecting to {provider}..."

        self.lbl_text = QLabel(init_msg)
        self.lbl_text.setStyleSheet("color: #E9D5FF; font-size: 12px; font-weight: bold; border: none; background: transparent;")
        layout.addWidget(self.lbl_text, stretch=1)

        self.dots_canvas = _ThinkingDotsCanvas(self)
        layout.addWidget(self.dots_canvas)

        # Hidden compatibility label in case any test checks lbl_dots
        self.lbl_dots = QLabel("⭐ ⭕ ⭕", self)
        self.lbl_dots.setVisible(False)
        self.dot_frames = ["⭐ ⭕ ⭕", "⭕ ⭐ ⭕", "⭕ ⭕ ⭐", "⭕ ⭐ ⭕"]
        self.dot_idx = 0

        self.timer = QTimer(self)
        self.timer.timeout.connect(self._tick)
        self.timer.start(320)

    def set_status(self, text: str):
        if not text:
            return
        icon = "⚡"
        if "Loading" in text or "RAM" in text or "weights" in text:
            icon = "⏳"
        elif "Generating" in text or "Local" in text:
            icon = "🧠"
        elif "Connecting" in text:
            icon = "📡"
        elif "Agent" in text or "agent" in text:
            icon = "🤖"
        elif "Running" in text or "shell_exec" in text or "exec" in text:
            icon = "🔧"
        elif "Tool" in text:
            icon = "🛠️"
        self.spinner.setText(icon)
        self.lbl_text.setText(text)

    def _tick(self):
        self.dots_canvas.advance()
        self.dot_idx = (self.dot_idx + 1) % len(self.dot_frames)

class MessageBubbleNew(QWidget):
    #: Image-URL previews decode off-thread and land here queued.
    _image_loaded = Signal(object, object, str, str)
    def __init__(self, role, content, meta=None, glass_opacity=0.72, accent_color="#C084FC",
                 attached_images=None, attached_files=None, is_ghost=False, is_live=False, chat_app=None, parent=None):
        super().__init__(parent)
        self.role = role
        self.is_user = (role == "user")
        #: Live stream bubbles show the animated ThinkingCard while empty;
        #: history-loaded empties render a static note instead (never a live
        #: "analyzing..." card in a chat the user never sent to).
        if content and role != "user":
            from cellium.core.utils import split_mood_first, strip_inline_mood_display
            content = strip_inline_mood_display(split_mood_first(content)[0])
        self.content = content
        self.meta = meta or {}
        self.glass_opacity = glass_opacity
        self.accent_color = accent_color
        self.attached_images = attached_images or []
        self.attached_files = attached_files or []
        self.is_ghost = is_ghost
        self.chat_app = chat_app
        self.memory_index = None  # index into session memory (NOT layout index)
        self.body_label = None
        self.thinking_card = None
        self.info_card = None
        self.info_expanded = False
        self.is_live = bool(is_live)
        self.show_raw = False
        self._body_sources = []
        self.btn_eye = None

        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.setSizePolicy(QSizePolicy.Policy.Preferred, QSizePolicy.Policy.Minimum)
        self.setMinimumWidth(140)
        self.max_allowed_w = 600
        self.init_ui()

    def _is_child_active(self, w: QWidget) -> bool:
        """True unless `w` was explicitly hidden (e.g. collapsed info_card).

        Never skip a newly added ChatBubbleBody just because Qt's async
        QEvent::ShowToParent hasn't fired yet (which caused Bug #8 & Bug #3)!
        """
        if w is None:
            return False
        if self.info_card is not None and w is self.info_card:
            return bool(self.info_expanded)
        if isinstance(w, (ChatBubbleBody, CodeBlockCard, ThoughtAccordionCard, AntigravityAgentWorkflow, AgentToolCard)):
            if w.isHidden() and not w.testAttribute(Qt.WidgetAttribute.WA_WState_ExplicitShowHide):
                w.show()
            return not w.isHidden()
        return not w.isHidden()

    def update_dynamic_width(self, max_allowed_w: int):
        self.max_allowed_w = max_allowed_w
        margin_h = self.layout_v.contentsMargins().left() + self.layout_v.contentsMargins().right()
        text_ideal = 100
        for i in range(self.layout_v.count()):
            item = self.layout_v.itemAt(i)
            w = item.widget() if item else None
            if self._is_child_active(w):
                if isinstance(w, ChatBubbleBody):
                    doc_w = w.get_ideal_width()
                    text_ideal = max(text_ideal, doc_w)
                elif isinstance(w, CodeBlockCard):
                    text_ideal = max(text_ideal, 420)
                elif isinstance(w, ThinkingCard):
                    text_ideal = max(text_ideal, 280)
                elif isinstance(w, AgentToolCard):
                    text_ideal = max(text_ideal, 420)
                elif isinstance(w, AntigravityAgentWorkflow):
                    text_ideal = max(text_ideal, 460)
                elif isinstance(w, ThoughtAccordionCard):
                    text_ideal = max(text_ideal, 500)
                elif self.info_card and w is self.info_card:
                    text_ideal = max(text_ideal, 420)
                elif hasattr(w, "pixmap") and w.pixmap() and not w.pixmap().isNull():
                    text_ideal = max(text_ideal, min(w.pixmap().width(), max_allowed_w))

        z = 1.0
        if self.chat_app is not None:
            z = float(getattr(self.chat_app, "zoom_level", 1.0) or 1.0)
        hdr_min = int((262 if self.role == "user" else 332) * max(1.0, z * 0.92))
        ideal_total = max(hdr_min, text_ideal + margin_h + 20)
        final_w = min(max(ideal_total, hdr_min), max(hdr_min, max_allowed_w))
        w_inner = max(60, final_w - margin_h)

        for i in range(self.layout_v.count()):
            item = self.layout_v.itemAt(i)
            w = item.widget() if item else None
            if isinstance(w, ChatBubbleBody):
                w._target_w = w_inner
                if w.width() != w_inner:
                    w.setMinimumWidth(min(w_inner, max(60, w.get_ideal_width())))
                    w.setMaximumWidth(w_inner)

        self.setFixedWidth(final_w)
        self.layout_v.invalidate()
        self.layout_v.activate()
        actual_h = self.heightForWidth(final_w)
        self.setFixedHeight(actual_h)
        self.updateGeometry()

    def hasHeightForWidth(self) -> bool:
        return True

    def heightForWidth(self, width: int) -> int:
        if not hasattr(self, "layout_v") or self.layout_v is None:
            return super().heightForWidth(width)
        margin_v = self.layout_v.contentsMargins().top() + self.layout_v.contentsMargins().bottom()
        margin_h = self.layout_v.contentsMargins().left() + self.layout_v.contentsMargins().right()
        w_inner = max(60, width - margin_h)
        total_h = margin_v
        visible_items = 0
        for i in range(self.layout_v.count()):
            item = self.layout_v.itemAt(i)
            w = item.widget()
            l = item.layout()
            if self._is_child_active(w):
                if isinstance(w, ChatBubbleBody):
                    w._target_w = w_inner
                    total_h += w.heightForWidth(w_inner)
                elif self.info_card is not None and w is self.info_card:
                    w.setFixedWidth(w_inner)
                    if w.layout() is not None:
                        w.layout().invalidate()
                        w.layout().activate()
                    # 7 compact info lines + margins = ~148px max
                    total_h += min(210, max(120, w.sizeHint().height()))
                elif w.hasHeightForWidth():
                    total_h += w.heightForWidth(w_inner)
                else:
                    total_h += w.sizeHint().height()
                visible_items += 1
            elif l:
                total_h += l.sizeHint().height()
                visible_items += 1
        if visible_items > 1:
            total_h += (visible_items - 1) * self.layout_v.spacing()
        return total_h + 6

    def sizeHint(self) -> QSize:
        if self.width() > 0:
            return QSize(self.width(), self.heightForWidth(self.width()))
        return super().sizeHint()

    def set_thinking_status(self, text: str):
        if hasattr(self, "thinking_card") and self.thinking_card:
            self.thinking_card.set_status(text)
            if self.chat_app and hasattr(self.chat_app, "update_all_bubble_geometries"):
                self.chat_app.update_all_bubble_geometries()

    def update_stream_text(self, text):
        self.content = text
        if self.thinking_card:
            self.layout_v.removeWidget(self.thinking_card)
            self.thinking_card.setVisible(False)
            self.thinking_card.deleteLater()
            self.thinking_card = None

        # Clean tool call markers from streaming display (single helper  - 
        # the old inline loop drifted from the commit-path cleaner).
        from cellium.core.utils import strip_tool_markers, split_mood_first, strip_inline_mood_display
        display_str = strip_tool_markers(text).strip()
        if not self.is_user:
            display_str = strip_inline_mood_display(split_mood_first(display_str)[0])
        
        # Real-time Antigravity-style thinking extraction during streaming.
        # split_think collects EVERY block (closed pairs in order + a
        # trailing unclosed one), so a second <think> can no longer drag the
        # actual answer into the thought card (giant card + missing reply).
        from cellium.core.utils import split_think
        display_str, _thoughts = split_think(display_str)
        thought_content = "\n\n - \n\n".join(t for t in _thoughts if t)
        # A runaway reasoning dump never stretches the layout: cap the card.
        if len(thought_content) > 4000:
            thought_content = (thought_content[:4000]
                               + "\n\n…(thought truncated for display)")

        # Update or create ThoughtAccordionCard live during streaming
        if thought_content:
            if not getattr(self, "thought_card", None):
                self.thought_card = ThoughtAccordionCard(thought_content, parent=self)
                # Insert at top of bubble
                self.layout_v.insertWidget(1 if self.layout_v.count() > 1 else 0, self.thought_card)
            else:
                self.thought_card.set_thoughts(thought_content)
        elif getattr(self, "thought_card", None) is not None and not display_str:
            pass

        if self.body_label:
            self.body_label.setHtmlText(self._body_html(display_str))
        else:
            self.body_label = ChatBubbleBody(self._body_html(display_str), self)
            self.layout_v.addWidget(self.body_label)
            self.body_label.show()
        self._body_sources = [(self.body_label, display_str)]

        # The stream bubble must GROW with the text: recompute its fixed
        # geometry on a throttle, or the fixed height goes stale, content
        # paints past the bubble's rect (the tear/overlap look), and only an
        # Info-click re-measures it. Throttled to ~8 Hz so fast models can't
        # jank the layout with a full re-measure per token.
        import time as _time
        _now = _time.monotonic()
        if _now - getattr(self, "_last_stream_geo", 0.0) >= 0.12:
            self._last_stream_geo = _now
            try:
                if self.chat_app and hasattr(self.chat_app, "update_all_bubble_geometries"):
                    self.chat_app.update_all_bubble_geometries()
                else:
                    self.update_dynamic_width(self.max_allowed_w)
            except RuntimeError:
                pass
        # Trigger dynamic width recalculation (recomputes fixed height so content never overflows)
        self.updateGeometry()

    def finalize_stream(self, final_text=None):
        """Finalizes streaming by parsing complete markdown into interactive CodeBlockCards and rich text.

        Renders the DISPLAY-clean text (no <think>, no tool markup, no mood
        line) - rendering the raw reply re-showed everything the stream had
        just stripped. The raw reply stays in ``self.content``/memory.
        """
        from cellium.core.utils import split_think, clean_chat_display
        if final_text is not None:
            self.content = final_text
        # Remove any existing ChatBubbleBody or CodeBlockCard widgets before final render
        for _i in range(self.layout_v.count() - 1, -1, -1):
            _it = self.layout_v.itemAt(_i)
            _w = _it.widget() if _it else None
            if isinstance(_w, (ChatBubbleBody, CodeBlockCard, ThinkingCard)):
                self.layout_v.removeWidget(_w)
                _w.setVisible(False)
                _w.deleteLater()
        self.body_label = None
        self.thinking_card = None
        self._body_sources = []
        raw = self.content
        if getattr(self, "thought_card", None) is None:
            _, _fin_thoughts = split_think(raw)
            if _fin_thoughts:
                _tc = "\n\n - \n\n".join(_fin_thoughts)
                if len(_tc) > 4000:
                    _tc = _tc[:4000] + "\n\n…(thought truncated for display)"
                self.thought_card = ThoughtAccordionCard(_tc, parent=self)
                self.layout_v.insertWidget(
                    1 if self.layout_v.count() > 1 else 0, self.thought_card)
                self.thought_card.show()
        self._render_normal_content(clean_chat_display(raw), self.is_user)
        # If info_card exists, keep it at the bottom of the bubble
        if self.info_card is not None:
            self.layout_v.removeWidget(self.info_card)
            self.layout_v.addWidget(self.info_card)
        if self.chat_app and hasattr(self.chat_app, "update_all_bubble_geometries"):
            self.chat_app.update_all_bubble_geometries()
            QTimer.singleShot(0, self.chat_app.update_all_bubble_geometries)
        else:
            self.update_dynamic_width(self.max_allowed_w)

    def _body_html(self, source: str) -> str:
        """Render a body chunk honoring the eye toggle (markdown vs raw source)."""
        if not self.show_raw:
            return format_cel_markdown(source)
        escaped = html.escape(source or "")
        return (f'<pre style="white-space: pre-wrap; word-wrap: break-word; '
                f'font-family: Consolas, Menlo, monospace; font-size: 12px; '
                f'color: #C4B5FD; background: rgba(10, 8, 20, 0.85); '
                f'border: 1px dashed rgba(168, 85, 247, 0.45); border-radius: 10px; '
                f'padding: 10px 12px; margin: 4px 0;">{escaped}</pre>')

    def _toggle_eye_mode(self):
        """Switch this bubble between rendered markdown (default) and raw source."""
        self.show_raw = not self.show_raw
        if self.btn_eye is not None:
            icon_name = "eye_open.svg" if self.show_raw else "eye_closed.svg"
            try:
                self.btn_eye.setIcon(QIcon(str(ASSETS_DIR / icon_name)))
                self.btn_eye.setToolTip("👁 Show rendered markdown" if self.show_raw else "👁 Show raw source")
            except RuntimeError:
                return
        pairs = list(getattr(self, "_body_sources", []) or [])
        if not pairs and self.body_label is not None:
            pairs = [(self.body_label, self.content or "")]
        for lbl, src in pairs:
            try:
                lbl.setHtmlText(self._body_html(src))
            except RuntimeError:
                continue
        self.updateGeometry()
        if self.chat_app and hasattr(self.chat_app, "update_all_bubble_geometries"):
            self.chat_app.update_all_bubble_geometries()
        else:
            self.update_dynamic_width(self.max_allowed_w)

    def init_ui(self):
        is_user = (self.role == "user")
        self.layout_v = QVBoxLayout(self)
        self.layout_v.setContentsMargins(14, 10, 14, 10)
        self.layout_v.setSpacing(6)

        hdr_layout = QHBoxLayout()
        hdr_layout.setContentsMargins(0, 0, 0, 0)
        hdr_layout.setSpacing(8)

        name = "You" if is_user else "Cel"
        name_lbl = QLabel(name)
        name_lbl.setStyleSheet("font-weight: bold; font-size: 11px; color: #C084FC; border: none; background: transparent;")
        time_str = self.meta.get("time", datetime.now().strftime("%H:%M"))
        time_lbl = QLabel(time_str)
        time_lbl.setStyleSheet("font-size: 10px; color: #7C6F98; border: none; background: transparent;")

        hdr_layout.addWidget(name_lbl)
        hdr_layout.addWidget(time_lbl)

        if self.is_ghost:
            ghost_badge = QLabel("🛑 [Stopped]")
            ghost_badge.setStyleSheet("font-size: 10px; font-weight: bold; color: #F87171; border: none;")
            hdr_layout.addWidget(ghost_badge)

        hdr_layout.addStretch()

        btn_style = "QPushButton { background: transparent; border: none; border-radius: 4px; } QPushButton:hover { background: rgba(147, 51, 234, 0.35); }"

        btn_eye = QPushButton()
        btn_eye.setIcon(QIcon(str(ASSETS_DIR / "eye_closed.svg")))
        btn_eye.setIconSize(QSize(15, 15))
        btn_eye.setFixedSize(26, 22)
        btn_eye.setToolTip("👁 Toggle raw source / rendered markdown")
        btn_eye.setStyleSheet(btn_style)
        btn_eye.clicked.connect(self._toggle_eye_mode)
        self.btn_eye = btn_eye
        hdr_layout.addWidget(btn_eye)

        if is_user:
            btn_copy = QPushButton()
            btn_copy.setIcon(QIcon(str(ASSETS_DIR / "copy.png")))
            btn_copy.setIconSize(QSize(15, 15))
            btn_copy.setFixedSize(26, 22)
            btn_copy.setToolTip("Copy message to clipboard")
            btn_copy.setStyleSheet(btn_style)
            btn_copy.clicked.connect(lambda: (
                QApplication.clipboard().setText(self.content),
                self.chat_app.show_toast("Copied to clipboard! 📋", icon="📋") if self.chat_app else None
            ))
            hdr_layout.addWidget(btn_copy)

            btn_edit = QPushButton()
            btn_edit.setIcon(QIcon(str(ASSETS_DIR / "edit.png")))
            btn_edit.setIconSize(QSize(15, 15))
            btn_edit.setFixedSize(26, 22)
            btn_edit.setToolTip("Edit message and regenerate")
            btn_edit.setStyleSheet(btn_style)
            btn_edit.clicked.connect(self._on_user_edit)
            hdr_layout.addWidget(btn_edit)

            self.retry_slider = SlideToRetry()
            self.retry_slider.triggered.connect(self._on_retry)
            hdr_layout.addWidget(self.retry_slider)
        else:
            self.btn_info = QPushButton("✨ Info")
            self.btn_info.setMinimumWidth(62)
            self.btn_info.setFixedHeight(22)
            self.btn_info.setSizePolicy(QSizePolicy.Policy.Minimum, QSizePolicy.Policy.Fixed)
            self.btn_info.setToolTip("✨ View token statistics, generation speed & model capabilities")
            self.btn_info.setStyleSheet("QPushButton { background: rgba(138, 43, 226, 0.25); border: 1px solid rgba(192, 132, 252, 0.35); border-radius: 5px; padding: 1px 8px; font-size: 10px; font-weight: bold; color: #E9D5FF; } QPushButton:hover { background: rgba(138, 43, 226, 0.55); color: #FFFFFF; }")
            self.btn_info.clicked.connect(self.toggle_info_card)
            hdr_layout.addWidget(self.btn_info)

            self.btn_tts = QPushButton()
            self.btn_tts.setIcon(QIcon(str(ASSETS_DIR / "tts.png")))
            self.btn_tts.setIconSize(QSize(16, 16))
            self.btn_tts.setFixedSize(26, 22)
            self.btn_tts.setToolTip("Speak with TTS (Kokoro / Edge)")
            self.btn_tts.setStyleSheet(btn_style)
            self.btn_tts.clicked.connect(self._trigger_tts)
            hdr_layout.addWidget(self.btn_tts)

            btn_copy = QPushButton()
            btn_copy.setIcon(QIcon(str(ASSETS_DIR / "copy.png")))
            btn_copy.setIconSize(QSize(15, 15))
            btn_copy.setFixedSize(26, 22)
            btn_copy.setToolTip("Copy message to clipboard")
            btn_copy.setStyleSheet(btn_style)
            btn_copy.clicked.connect(lambda: (
                QApplication.clipboard().setText(self.content),
                self.chat_app.show_toast("Copied to clipboard! 📋", icon="📋") if self.chat_app else None
            ))
            hdr_layout.addWidget(btn_copy)

            btn_edit = QPushButton()
            btn_edit.setIcon(QIcon(str(ASSETS_DIR / "edit.png")))
            btn_edit.setIconSize(QSize(15, 15))
            btn_edit.setFixedSize(26, 22)
            btn_edit.setToolTip("Edit Cel's message in-place")
            btn_edit.setStyleSheet(btn_style)
            btn_edit.clicked.connect(self._on_user_edit)
            hdr_layout.addWidget(btn_edit)

            btn_branch = QPushButton()
            btn_branch.setIcon(QIcon(str(ASSETS_DIR / "branch.png")))
            btn_branch.setIconSize(QSize(16, 16))
            btn_branch.setFixedSize(26, 22)
            btn_branch.setToolTip("Branch conversation from this point into a new chat session")
            btn_branch.setStyleSheet(btn_style)
            btn_branch.clicked.connect(self._on_branch)
            hdr_layout.addWidget(btn_branch)

        self.layout_v.addLayout(hdr_layout)

        if self.attached_images:
            for img_path in self.attached_images:
                if os.path.exists(img_path):
                    pix = QPixmap(img_path)
                    if not pix.isNull():
                        img_lbl = QLabel()
                        scaled = pix.scaledToWidth(min(380, pix.width()), Qt.TransformationMode.SmoothTransformation)
                        img_lbl.setPixmap(scaled)
                        img_lbl.setStyleSheet("border-radius: 10px; border: 1px solid rgba(255,255,255,0.1);")
                        self.layout_v.addWidget(img_lbl)

        if self.attached_files:
            for f_info in self.attached_files:
                f_card = QFrame()
                f_card.setStyleSheet("background: rgba(0,0,0,0.35); border: 1px solid rgba(255,255,255,0.08); border-radius: 8px;")
                f_h = QHBoxLayout(f_card)
                f_h.setContentsMargins(8, 6, 8, 6)
                f_lbl = QLabel(f"📄 {f_info.get('name', 'File')} ({f_info.get('size_str', '')})")
                f_lbl.setStyleSheet("font-size: 11px; color: #81C784; font-weight: bold; border: none;")
                f_h.addWidget(f_lbl)
                self.layout_v.addWidget(f_card)

        display_text = self.content
        if is_user and display_text.startswith("Name - "):
            display_text = display_text.split("Prompt - ", 1)[-1]

        if not is_user and not display_text and getattr(self, "is_live", False):
            model_name = self.meta.get("model", "")
            provider_name = ""
            if self.chat_app and hasattr(self.chat_app, "settings"):
                provider_name = self.chat_app.settings.get("selected_provider", "")
            self.thinking_card = ThinkingCard(provider=provider_name, model_name=model_name, parent=self)
            self.layout_v.addWidget(self.thinking_card)
        elif not is_user and not display_text:
            # History-loaded empty (interrupted turn): a static note, never
            # a live "analyzing..." card in a chat the user never sent to.
            _stop_lbl = QLabel("(interrupted - no reply text)")
            _stop_lbl.setStyleSheet("color: rgba(233,213,255,0.45); font-size: 11px; font-style: italic; border: none; background: transparent;")
            self.layout_v.addWidget(_stop_lbl)
        else:
            # Parse <think>...</think> blocks for Antigravity-style collapsible
            # thoughts - EVERY block is collected, never rendered as body text.
            from cellium.core.utils import split_think
            display_text, _init_thoughts = split_think(display_text)
            if _init_thoughts:
                _tc = "\n\n - \n\n".join(_init_thoughts)
                if len(_tc) > 4000:
                    _tc = _tc[:4000] + "\n\n…(thought truncated for display)"
                thought_card = ThoughtAccordionCard(_tc, parent=self)
                self.layout_v.addWidget(thought_card)

            # Parse agent actions: collect all tool calls into an Antigravity-style unified workflow tray
            pattern = r'<agent_action tool="([^"]+)" args="([^"]+)" status="([^"]+)"(?: diff="([^"]*)")?>(.*?)</agent_action>'
            matches = list(re.finditer(pattern, display_text, flags=re.DOTALL))
            if matches:
                # Extract conversational text by stripping agent_action tags
                clean_conv_text = re.sub(pattern, '', display_text, flags=re.DOTALL).strip()
                
                tool_items = []
                for m in matches:
                    t_name = m.group(1)
                    a_str = m.group(2)
                    st = m.group(3)
                    d_str = m.group(4)
                    res = m.group(5)
                    try:
                        args = json.loads(html.unescape(a_str))
                    except Exception:
                        args = {"args": a_str}
                    tool_items.append((t_name, args, st, html.unescape(res), html.unescape(d_str) if d_str else None))
                
                # Render unified Antigravity workflow tray
                agent_tray = AntigravityAgentWorkflow(tool_items, parent=self)
                self.layout_v.addWidget(agent_tray)
                
                # Render conversational answer cleanly separated below agent workflow
                if clean_conv_text:
                    self._render_normal_content(clean_conv_text, is_user)
            else:
                self._render_normal_content(display_text, is_user)

        self.adjustSize()
        self.updateGeometry()

    def _render_normal_content(self, display_text, is_user):
        # Detect image URLs in assistant messages (Gemini often returns image links)
        image_urls = self._extract_image_urls(display_text)
        text_for_display = display_text
        if text_for_display and not is_user:
            from cellium.core.utils import split_mood_first, strip_inline_mood_display
            text_for_display = strip_inline_mood_display(split_mood_first(text_for_display)[0])
        for url in image_urls:
            text_for_display = text_for_display.replace(url, "").strip()
        
        self._body_sources = []
        parts = text_for_display.split("```")
        for idx, part in enumerate(parts):
            if idx % 2 == 0:
                clean_chunk = part.strip()
                if clean_chunk:
                    txt_lbl = ChatBubbleBody(self._body_html(clean_chunk), self)
                    self.layout_v.addWidget(txt_lbl)
                    if not self.isHidden():
                        txt_lbl.show()
                    self._body_sources.append((txt_lbl, clean_chunk))
                    if self.body_label is None:
                        self.body_label = txt_lbl
            else:
                lines = part.split("\n", 1)
                lang = lines[0].strip() or "code"
                code_body = lines[1] if len(lines) > 1 else ""
                card = CodeBlockCard(lang, code_body, self)
                self.layout_v.addWidget(card)
                if not self.isHidden():
                    card.show()
        
        # Add image previews for detected URLs
        if image_urls and not is_user:
            for url in image_urls:
                self._add_image_preview(url)

    def _extract_image_urls(self, text):
        """Extract image URLs from text (Gemini, etc.)"""
        import re
        # Match common image URL patterns
        url_pattern = r'https?://[^\s\)\]\}]+\.(?:png|jpg|jpeg|gif|webp|bmp|svg)(?:\?[^\s\)\]\}]*)?'
        urls = re.findall(url_pattern, text, re.IGNORECASE)
        # Also match markdown image syntax ![alt](url)
        md_pattern = r'!\[.*?\]\((https?://[^\s\)]+)\)'
        urls.extend(re.findall(md_pattern, text, re.IGNORECASE))
        # Deduplicate
        return list(dict.fromkeys(urls))

    def _add_image_preview(self, url):
        """Add an image preview widget for a URL"""
        img_lbl = QLabel()
        img_lbl.setStyleSheet("border-radius: 10px; border: 1px solid rgba(255,255,255,0.1); background: rgba(0,0,0,0.3);")
        img_lbl.setAlignment(Qt.AlignmentFlag.AlignCenter)
        img_lbl.setMinimumHeight(120)
        img_lbl.setMaximumWidth(380)
        
        # Show loading placeholder
        img_lbl.setText("📷 Loading image...")
        img_lbl.setStyleSheet(img_lbl.styleSheet() + " color: #888; font-size: 12px;")
        
        # Load image asynchronously. Delivery is a queued Signal, NOT
        # QTimer.singleShot: the loader runs in a threading.Thread with no Qt
        # event loop, so a singleShot posted there never fires (previews stuck
        # on "Loading..." forever), and the error-path lambda read a dead `e`
        # (NameError - `except ... as e` is deleted on block exit). Decoding
        # to QImage off-thread is safe; the slot converts to QPixmap in GUI.
        def _emit(label, img, url, err=""):
            try:
                self._image_loaded.emit(label, img, url, err)
            except RuntimeError:
                pass  # bubble died while the download was in flight

        def load_image():
            try:
                import urllib.request
                req = urllib.request.Request(url, headers={'User-Agent': 'CelStudio/1.0'})
                with urllib.request.urlopen(req, timeout=10) as resp:
                    data = resp.read()
                from PySide6.QtGui import QImage
                img = QImage()
                ok = img.loadFromData(data)
                if ok and not img.isNull():
                    img = img.scaledToWidth(min(380, img.width()), Qt.TransformationMode.SmoothTransformation)
                    _emit(img_lbl, img, url)
                else:
                    _emit(img_lbl, None, url)
            except Exception as e:
                _emit(img_lbl, None, url, str(e))

        try:
            self._image_loaded.connect(
                self._schedule_image_preview,
                Qt.ConnectionType.UniqueConnection)
        except (RuntimeError, TypeError):
            pass
        import threading
        threading.Thread(target=load_image, daemon=True).start()
        self.layout_v.addWidget(img_lbl)

    def _schedule_image_preview(self, label, pixmap, url, error=None):
        """Slot for the queued image signal (always runs in the GUI thread)."""
        try:
            from PySide6.QtGui import QImage, QPixmap
            if isinstance(pixmap, QImage):
                pixmap = QPixmap.fromImage(pixmap)
        except Exception:
            pass
        self._update_image_preview(label, pixmap, url, error)

    def _update_image_preview(self, label, pixmap, url, error=None):
        try:
            if not label or label.isHidden() or not label.isVisible():
                pass
            if pixmap and not pixmap.isNull():
                label.setPixmap(pixmap)
                label.setText("")
                label.setStyleSheet("border-radius: 10px; border: 1px solid rgba(255,255,255,0.1);")
                # Make clickable for full-screen view
                label.mousePressEvent = lambda e: self._show_fullscreen_image(pixmap, url)
                label.setCursor(Qt.CursorShape.PointingHandCursor)
                label.setToolTip(f"Click to view full-size\n{url}")
            else:
                label.setText(f"📷 Failed to load image\n{url}")
                label.setStyleSheet(label.styleSheet() + " color: #F87171; font-size: 11px;")
        except (RuntimeError, Exception):
            pass

    def _show_fullscreen_image(self, pixmap, url):
        """Show image in full-screen modal"""
        from PySide6.QtWidgets import QDialog, QVBoxLayout, QLabel, QPushButton
        dialog = QDialog(self)
        dialog.setWindowFlags(Qt.WindowType.FramelessWindowHint | Qt.WindowType.Dialog)
        dialog.setStyleSheet("background: rgba(0, 0, 0, 0.95);")
        dialog.setModal(True)
        
        layout = QVBoxLayout(dialog)
        layout.setContentsMargins(0, 0, 0, 0)
        
        img_label = QLabel()
        img_label.setAlignment(Qt.AlignmentFlag.AlignCenter)
        # Scale to fit screen
        screen = QApplication.primaryScreen().geometry()
        max_w = int(screen.width() * 0.9)
        max_h = int(screen.height() * 0.9)
        scaled = pixmap.scaled(max_w, max_h, Qt.AspectRatioMode.KeepAspectRatio, Qt.TransformationMode.SmoothTransformation)
        img_label.setPixmap(scaled)
        layout.addWidget(img_label)
        
        # Close button
        btn_close = QPushButton("Close")
        btn_close.setIcon(QIcon(str(ASSETS_DIR / "icons" / "ui_x.svg")))
        btn_close.setIconSize(QSize(14, 14))
        btn_close.setFixedHeight(40)
        btn_close.setStyleSheet("""
            QPushButton {
                background: rgba(147, 51, 234, 0.7);
                color: white;
                border: none;
                border-radius: 8px;
                font-weight: bold;
                font-size: 13px;
            }
            QPushButton:hover { background: #9333EA; }
        """)
        btn_close.clicked.connect(dialog.accept)
        layout.addWidget(btn_close, alignment=Qt.AlignmentFlag.AlignCenter)
        
        dialog.exec()

    def _on_user_edit(self):
        if self.chat_app:
            self.chat_app.enter_edit_mode(self)

    def _on_retry(self):
        if self.chat_app:
            self.chat_app.retry_message(self)

    def _on_branch(self):
        if self.chat_app:
            self.chat_app.branch_chat_at(self)

    def _trigger_tts(self):
        main_win = self.chat_app
        if not main_win:
            return

        # Toggle stop if this bubble is already playing
        if getattr(main_win, "active_tts_bubble", None) is self:
            main_win.stop_current_tts()
            return

        # If another bubble is speaking, halt it first
        if getattr(main_win, "active_tts_bubble", None) is not None:
            main_win.stop_current_tts()

        skip_asterisks = bool(main_win.settings.get("tts_skip_asterisks", True))
        speak_text = clean_for_tts(self.content, skip_asterisks=skip_asterisks)
        if not speak_text:
            main_win.show_toast("No speakable text found!", icon="⚠️")
            return

        voice_host = main_win.settings.get("voice_host", "Kokoro (Offline)")
        selected_voice = main_win.settings.get("tts_voice", "af_heart" if voice_host == "Kokoro (Offline)" else "en-US-JennyNeural")

        main_win.active_tts_bubble = self
        if hasattr(self, "btn_tts") and self.btn_tts:
            self.btn_tts.setIcon(QIcon())
            self.btn_tts.setText("⏹")
            self.btn_tts.setToolTip("Stop audio playback")
            self.btn_tts.setStyleSheet("""
                QPushButton {
                    background: rgba(239, 68, 68, 0.7);
                    color: #FFFFFF;
                    border: 1.5px solid #EF4444;
                    border-radius: 6px;
                    font-weight: bold;
                    font-size: 13px;
                }
                QPushButton:hover { background: #DC2626; }
            """)

        if not hasattr(main_win, "_tts_threads"):
            main_win._tts_threads = set()

        # Properly parent QThread to main window to prevent garbage collector destroying running C++ thread
        thread = QThread(main_win)
        main_win._tts_threads.add(thread)

        def _on_finished():
            if hasattr(self, "btn_tts") and self.btn_tts:
                self.btn_tts.setText("")
                self.btn_tts.setIcon(QIcon(str(ASSETS_DIR / "tts.png")))
                self.btn_tts.setIconSize(QSize(16, 16))
                self.btn_tts.setToolTip("Speak with TTS (Kokoro / Edge)")
                self.btn_tts.setStyleSheet("""
                    QPushButton { background: transparent; border: none; border-radius: 4px; padding: 2px; }
                    QPushButton:hover { background: rgba(147, 51, 234, 0.3); }
                """)
            if getattr(main_win, "active_tts_bubble", None) is self:
                main_win.active_tts_bubble = None
                main_win.active_tts_worker = None
            # TTS end re-measures the bubble: the finished-talking narrow
            # wrap came from a stale fixed width. Queued to the GUI thread.
            try:
                from PySide6.QtCore import QTimer as _QTimer
                _fn = getattr(main_win, "update_all_bubble_geometries", None)
                if callable(_fn):
                    _QTimer.singleShot(0, _fn)
            except Exception:
                pass

        if voice_host == "Edge TTS (Online)":
            main_win.show_toast("Edge TTS online audio started...", icon="🔊")
            worker = EdgeTTSStreamingWorker(speak_text, voice=selected_voice, volume=tts_gain_from_settings(main_win.settings))
        else:
            main_win.show_toast("Kokoro offline audio stream started...", icon="🔊")
            worker = KokoroStreamingWorker(speak_text, voice=selected_voice, speed=1.0, volume=tts_gain_from_settings(main_win.settings))

        worker.moveToThread(thread)
        thread.started.connect(worker.run)
        worker.finished.connect(_on_finished)
        worker.finished.connect(thread.quit)
        worker.finished.connect(worker.deleteLater)
        thread.finished.connect(lambda: main_win._tts_threads.discard(thread))
        thread.finished.connect(thread.deleteLater)

        main_win.active_tts_worker = worker
        main_win.active_tts_thread = thread
        thread.start()

    def toggle_info_card(self):
        if not self.info_card:
            self.info_card = QFrame(self)
            self.info_card.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Maximum)
            z = float(getattr(self.chat_app, "zoom_level", 1.0) or 1.0) if self.chat_app else 1.0
            info_px = max(10, int(round(11 * z)))
            self.info_card.setStyleSheet(
                f"QFrame {{ background: rgba(14, 10, 24, 0.95); border: 1.5px solid #9333EA; border-radius: 8px; }} "
                f"QLabel {{ color: #E9D5FF; font-size: {info_px}px; border: none; background: transparent; padding: 0px; margin: 0px; }}"
            )
            inf_v = QVBoxLayout(self.info_card)
            inf_v.setContentsMargins(12, 8, 12, 8)
            inf_v.setSpacing(3)

            model_name = self.meta.get("model") or "Cerebras Fast Cloud"
            if "Offline" in model_name and ":" in model_name:
                model_name = model_name.split(":", 1)[1].strip()
                model_name = model_name.replace(".gguf", "").replace(".GGUF", "")
            turn_tokens = self.meta.get("turn_tokens", 0)
            think_time = self.meta.get("think_time", 0.0)
            speed = f"{turn_tokens / max(0.01, think_time):.1f}" if think_time else " - "

            m_lower = model_name.lower()
            if any(k in m_lower for k in ["vision", "vl", "gemini", "gpt-4o", "claude-3", "pixtral"]):
                cap_str = "🖼️ Vision & Multimodal"
                files_str = "Images (.png, .jpg, .webp), Text & Code (.py, .txt, .json, .md)"
            else:
                cap_str = "💬 Conversational Text & Code"
                files_str = "Text, Python, JSON, Markdown, Shell, CSV, Logs"

            words = len(self.content.split())
            letters = len(self.content)
            for lbl_text in [
                f"🏷️ Model: <b>{model_name}</b>",
                f"✨ Capabilities: <b>{cap_str}</b>",
                f"📂 Files Supported: <b>{files_str}</b>",
                f"🍪 Tokens: <b>{turn_tokens:,}</b>",
                f"⏱️ Think Time: <b>{think_time}s</b>",
                f"⚡ Speed: <b>{speed} tok/s</b>",
                f"📝 Words: <b>{words:,}</b>  •  Letters: <b>{letters:,}</b>",
            ]:
                lbl = QLabel(lbl_text, self.info_card)
                lbl.setTextFormat(Qt.TextFormat.RichText)
                lbl.setWordWrap(True)
                lbl.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Fixed)
                inf_v.addWidget(lbl)
                lbl.show()

            self.layout_v.addWidget(self.info_card)
            self.info_card.show()
            self.info_expanded = True
            self.btn_info.setText("🔼 Info")
        else:
            self.info_expanded = not self.info_expanded
            self.info_card.setVisible(self.info_expanded)
            self.btn_info.setText("🔼 Info" if self.info_expanded else "✨ Info")

        # Reflow chat geometry cleanly so info card never clips or squishes bubble
        if self.chat_app and hasattr(self.chat_app, "update_all_bubble_geometries"):
            self.chat_app.update_all_bubble_geometries()
            if hasattr(self.chat_app, "scroll_bottom"):
                self.chat_app.scroll_bottom(force=False)
        else:
            self.setFixedHeight(self.heightForWidth(self.width()))
            self.updateGeometry()

    def paintEvent(self, event):
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing)
        w, h = self.width(), self.height()
        r = 16.0
        rect = QRectF(1.5, 1.5, w - 3.0, h - 3.0)
        path = QPainterPath()

        r = 24.0 # ultra soft radius
        if self.role == "user":
            path.addRoundedRect(rect, r, r)
            bg = QColor(48, 30, 74, int(self.glass_opacity * 255)) # Violet-tinted liquid glass
            border = QColor(192, 132, 252, 28)
        else:
            path.addRoundedRect(rect, r, r)
            if self.is_ghost:
                bg = QColor(34, 22, 56, 130)
                border = QColor(192, 132, 252, 20)
            else:
                bg = QColor(18, 12, 34, int(min(0.9, self.glass_opacity) * 255)) # Violet glass assistant background
                border = QColor(192, 132, 252, 26)

        painter.setBrush(QBrush(bg))
        if border.alpha() > 0:
            painter.setPen(QPen(border, 1.0))
        else:
            painter.setPen(Qt.PenStyle.NoPen)
        painter.drawPath(path)

# ------------------------------------------------------------------ Main Window



```

---

## `cellium/ui/chat/glass.py`

```python
#!/usr/bin/env python3
"""
CelStudio Cerebrium - Native PySide6 Desktop Application
Liquid Glass UI, Neon Glow Saturation & Dynamic Color-Shifting Wallpaper Engine
100% LGPL PySide6 Standard | Central Venv | Strict Signals
Telegram-Style Glass Input | Inbuilt Emoji Picker | Multi-Engine STT | 100% Inbuilt Views
Animal Crossing / Scratchin Melodi Musical Cel Voice | Cozy Sound System | Zero Popups
"""

import sys
import os
import io
import json
import time
import tempfile
import uuid
import base64
import hashlib
import threading
import requests
import urllib.request
import urllib.error
import subprocess
import math
import gc
import wave
import struct
import ctypes
import re
import shutil
import html
import queue
from pathlib import Path
from datetime import datetime
import numpy as np

# ============================================================
# GLOBAL REAL-TIME LOGGING SYSTEM - Immediate stdout/stderr flush
# ============================================================
_original_print = print

# --- CROSS IMPORTS ---
from cellium.core.logger import *
from cellium.core.config import *
from cellium.core.utils import *
from cellium.core.tools import *
from cellium.services.sound_engine import *
from cellium.services.ai_llama import *
from cellium.services.audio_stt import *
from cellium.services.audio_tts import *
from cellium.services.ai_workers import *

#: Fallback frost radius used when a panel is built before settings are read.
DEFAULT_GLASS_BLUR = 16


class GlassPanel(QFrame):
    def __init__(self, radius=18, parent=None, panel_opacity=None, blur=None):
        super().__init__(parent)
        self.radius = radius
        self.panel_opacity = panel_opacity if panel_opacity is not None else 0.88
        self.blur_radius = DEFAULT_GLASS_BLUR if blur is None else int(max(0, blur))
        self._backdrop = None
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.setStyleSheet("GlassPanel { background: transparent; border: none; }")

    def set_blur(self, radius):
        """Apply the persisted ``glass_blur`` radius (0-64 px)."""
        try:
            r = int(max(0, min(64, radius)))
        except (TypeError, ValueError):
            r = DEFAULT_GLASS_BLUR
        if r != self.blur_radius:
            self.blur_radius = r
            self.update()

    def _resolve_backdrop(self):
        """Find the wallpaper widget this panel should frost over."""
        if self._backdrop is not None:
            return self._backdrop
        win = self.window()
        if win is None:
            return None
        for child in win.findChildren(QWidget):
            if hasattr(child, "frost_pixmap"):
                self._backdrop = child
                return child
        return None

    @Property(int)
    def drawer_width(self):
        return self.width()

    @drawer_width.setter
    def drawer_width(self, w):
        self.setFixedWidth(w)

    def set_panel_opacity(self, opacity):
        self.panel_opacity = max(0.0, min(1.0, opacity))
        self.update()

    def paintEvent(self, event):
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing)
        r = self.rect().adjusted(1, 1, -1, -1)
        
        # Backdrop frost. Qt has no backdrop-filter, so sample the wallpaper
        # widget's blurred render and clip it to this panel's rounded rect.
        if self.blur_radius > 0 and self.panel_opacity > 0.15:
            backdrop = self._resolve_backdrop()
            if backdrop is not None:
                shot = backdrop.frost_pixmap(self.blur_radius)
                if shot is not None and not shot.isNull():
                    # mapFromGlobal, not mapTo: toasts are siblings of the
                    # wallpaper (both children of the main window), and mapTo
                    # warns whenever the target is not a strict ancestor.
                    pos = self.mapFromGlobal(backdrop.mapToGlobal(QPoint(0, 0)))
                    sx = shot.width() / max(1, backdrop.width())
                    sy = shot.height() / max(1, backdrop.height())
                    clip = QPainterPath()
                    clip.addRoundedRect(QRectF(r), self.radius, self.radius)
                    src = QRectF(
                        pos.x() * sx, pos.y() * sy,
                        max(1.0, self.width() * sx),
                        max(1.0, self.height() * sy),
                    )
                    painter.save()
                    painter.setClipPath(clip)
                    painter.drawPixmap(QRectF(self.rect()), shot, src)
                    painter.restore()

        # Backup-style glass: black base (14, 11, 24) + purple border (168, 85, 247)
        # Scaled by panel_opacity. Frost and fill trade off instead of
        # stacking, so cranking the blur does not turn panels into tar.
        if self.panel_opacity <= 0.15:
            # Just outline - no fill
            painter.setBrush(Qt.BrushStyle.NoBrush)
            pen_color = QColor(168, 85, 247, int(50 * self.panel_opacity * 3))
            painter.setPen(QPen(pen_color, 1.5))
            painter.drawRoundedRect(r, self.radius, self.radius)
        else:
            # Solid glass with opacity scaling
            frost_relief = min(90, int(self.blur_radius * 1.4))
            bg_alpha = int(max(70, 210 - frost_relief) * self.panel_opacity)
            border_alpha = int((50 + min(45, self.blur_radius)) * self.panel_opacity)
            bg = QColor(14, 11, 24, bg_alpha)
            border = QColor(168, 85, 247, border_alpha)
            
            painter.setBrush(QBrush(bg))
            painter.setPen(QPen(border, 1.2))
            painter.drawRoundedRect(r, self.radius, self.radius)

# ------------------------------------------------------------------ Multi-Kaomoji Animated Face Orb
class GlassToast(GlassPanel):
    def __init__(self, parent=None):
        super().__init__(radius=14, parent=parent)
        self.setFixedHeight(46)
        self.setVisible(False)
        self.layout_h = QHBoxLayout(self)
        self.layout_h.setContentsMargins(14, 6, 14, 6)
        self.layout_h.setSpacing(8)

        self.lbl_icon = QLabel("✨")
        self.lbl_icon.setStyleSheet("font-size: 16px; border: none; background: transparent;")
        self.lbl_msg = QLabel("Message")
        self.lbl_msg.setStyleSheet("color: #F8F4FF; font-size: 12px; font-weight: bold; border: none; background: transparent;")
        self.layout_h.addWidget(self.lbl_icon)
        self.layout_h.addWidget(self.lbl_msg)
        self.timer_hide = QTimer(self)
        self.timer_hide.setSingleShot(True)
        self.timer_hide.timeout.connect(lambda: self.setVisible(False))

    def show_toast(self, message, icon="✨", duration_ms=2800):
        self.lbl_icon.setText(icon)
        self.lbl_msg.setText(message)
        self.adjustSize()
        if self.parent():
            pw, ph = self.parent().width(), self.parent().height()
            self.move(int((pw - self.width()) / 2), ph - 90)
        self.setVisible(True)
        self.raise_()
        self.timer_hide.start(duration_ms)

# ------------------------------------------------------------------ Inbuilt View 1: Model Hub

class ChatInputEdit(QTextEdit):
    returnPressed = Signal()
    filePasted = Signal()
    historyUp = Signal()
    historyDown = Signal()

    def __init__(self, parent=None):
        super().__init__(parent)
        self.setAcceptRichText(False)
        self.setLineWrapMode(QTextEdit.LineWrapMode.WidgetWidth)
        self.setVerticalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAsNeeded)
        self.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.MinimumExpanding)
        self.setMinimumWidth(100)
        self.history = []
        self.history_index = -1
        self.current_draft = ""
        self.document().documentLayout().documentSizeChanged.connect(self.auto_resize)

    def text(self) -> str:
        return self.toPlainText()

    def clear(self):
        self.setPlainText("")
        self.auto_resize()
        parent = self.parent()
        if parent:
            parent.setFixedHeight(58)

    def auto_resize(self, *args):
        doc_h = int(math.ceil(self.document().size().height()))
        new_h = max(38, min(140, doc_h + 12))
        self.setFixedHeight(new_h)
        # Also resize parent input pill to accommodate growing text
        parent = self.parent()
        if parent:
            parent.setFixedHeight(new_h + 20)

    def add_history(self, text: str):
        if text.strip() and (not self.history or self.history[-1] != text.strip()):
            self.history.append(text.strip())
        self.history_index = -1
        self.current_draft = ""

    def keyPressEvent(self, event):
        key = event.key()
        mods = event.modifiers()

        # Enter to send (without Shift)
        if key in (Qt.Key.Key_Return, Qt.Key.Key_Enter) and not (mods & Qt.KeyboardModifier.ShiftModifier):
            self.returnPressed.emit()
            return

        # Bare PageUp/PageDown - smoothly scroll the active chat / view!
        if key in (Qt.Key.Key_PageUp, Qt.Key.Key_PageDown) and not (mods & Qt.KeyboardModifier.ShiftModifier):
            mw = self.window()
            if mw is not None and hasattr(mw, "page_scroll_active_view"):
                mw.page_scroll_active_view(up=(key == Qt.Key.Key_PageUp))
                event.accept()
                return

        # Shift+PageUp/PageDown - browse full input history (unsent draft preserved)
        if key in (Qt.Key.Key_PageUp, Qt.Key.Key_PageDown) and (mods & Qt.KeyboardModifier.ShiftModifier):
            enabled = True
            try:
                mw = self.window()
                if mw is not None and hasattr(mw, "settings"):
                    enabled = bool(mw.settings.get("history_shift_nav", True))
            except Exception:
                enabled = True
            if enabled:
                self._nav_history(1 if key == Qt.Key.Key_PageUp else -1)
                return

        # Up/Down for history navigation only at first/last line
        elif key == Qt.Key.Key_Up:
            cursor = self.textCursor()
            if cursor.blockNumber() == 0 and cursor.positionInBlock() == 0:
                self._nav_history(1)
                return
        elif key == Qt.Key.Key_Down:
            cursor = self.textCursor()
            if cursor.blockNumber() == self.document().blockCount() - 1 and cursor.positionInBlock() == len(cursor.block().text()):
                self._nav_history(-1)
                return

        # Play animalese typing sound for user input (moved from Cel's voice)
        if key not in (Qt.Key.Key_Shift, Qt.Key.Key_Control, Qt.Key.Key_Alt, Qt.Key.Key_Meta,
                       Qt.Key.Key_CapsLock, Qt.Key.Key_Escape, Qt.Key.Key_Tab,
                       Qt.Key.Key_Backspace, Qt.Key.Key_Delete, Qt.Key.Key_Home,
                       Qt.Key.Key_End, Qt.Key.Key_PageUp, Qt.Key.Key_PageDown,
                       Qt.Key.Key_Left, Qt.Key.Key_Right, Qt.Key.Key_Up, Qt.Key.Key_Down):
            # Only play for actual character input
            if event.text() and len(event.text()) == 1:
                main_win = self.window()
                if main_win and hasattr(main_win, "play_user_typing_sound"):
                    # The *user's* channel. Cel's typing-voice setting used to
                    # decide what your own keyboard sounded like, so the two
                    # could never be different.
                    try:
                        main_win.play_user_typing_sound(event.text())
                    except Exception:
                        pass

        # Explicitly allow standard navigation keys to pass through to QTextEdit
        # This ensures Ctrl+Left/Right, Home, End, Ctrl+Home/End, etc. work
        super().keyPressEvent(event)

    def _nav_history(self, direction: int):
        if not self.history:
            return
        if self.history_index == -1 and direction == 1:
            # Capture unsent draft (may contain text user is still typing)
            self.current_draft = self.toPlainText()
            self.history_index = len(self.history) - 1
            self.setPlainText(self.history[self.history_index])
        elif self.history_index != -1:
            new_idx = self.history_index - direction
            if 0 <= new_idx < len(self.history):
                self.history_index = new_idx
                self.setPlainText(self.history[self.history_index])
            elif new_idx >= len(self.history):
                self.history_index = -1
                self.setPlainText(self.current_draft)

    def dragEnterEvent(self, event):
        mime = event.mimeData()
        if mime.hasUrls() or mime.hasImage() or mime.hasText():
            event.acceptProposedAction()
        else:
            super().dragEnterEvent(event)

    def dragMoveEvent(self, event):
        mime = event.mimeData()
        if mime.hasUrls() or mime.hasImage() or mime.hasText():
            event.acceptProposedAction()
        else:
            super().dragMoveEvent(event)

    def dropEvent(self, event):
        mime = event.mimeData()
        if mime.hasUrls():
            event.acceptProposedAction()
            local_paths = [u.toLocalFile() for u in mime.urls() if u.isLocalFile()]
            if local_paths:
                mw = self.window()
                if mw and hasattr(mw, "attach_files_from_urls"):
                    mw.attach_files_from_urls(local_paths)
                    return
        super().dropEvent(event)

    def insertFromMimeData(self, source):
        if source.hasUrls():
            local_paths = [u.toLocalFile() for u in source.urls() if u.isLocalFile()]
            if local_paths:
                mw = self.window()
                if mw and hasattr(mw, "attach_files_from_urls"):
                    mw.attach_files_from_urls(local_paths)
                    return
        if source.hasImage() or (source.hasText() and len(source.text()) > 1200):
            self.filePasted.emit()
        else:
            super().insertFromMimeData(source)


```

---

## `cellium/ui/chat/timeline.py`

```python
#!/usr/bin/env python3
"""Wave K13 - chat timeline spine rail.

ChatTimelineHost replaces the plain chat_content QWidget: it paints a
decorative vertical spine (gradient line + role-colored node dots) down the
left gutter of the conversation, behind every bubble. Bubbles start at the
44px left layout margin, so the rail band never overlaps a child widget.
"""

from PySide6.QtCore import QEvent, QPointF, QRect, Qt, QTimer
from PySide6.QtGui import QBrush, QColor, QLinearGradient, QPainter, QPen
from PySide6.QtWidgets import QWidget

RAIL_X = 22.0
GUTTER_W = 44

_COLOR_USER = "#60A5FA"
_COLOR_CEL = "#C084FC"
_COLOR_OTHER = "#A78BFA"


class ChatTimelineHost(QWidget):
    """chat_content host that draws the timeline spine behind its children."""

    def __init__(self, parent=None):
        super().__init__(parent)
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self._rail_nodes = []
        # Parent-owned single-shot timers: static QTimer.singleShot would hold a
        # strong ref to the window and keep it alive into interpreter teardown.
        self._rail_t0 = QTimer(self)
        self._rail_t0.setSingleShot(True)
        self._rail_t0.setInterval(0)
        self._rail_t0.timeout.connect(self.refresh_rail)
        self._rail_t90 = QTimer(self)
        self._rail_t90.setSingleShot(True)
        self._rail_t90.setInterval(90)
        self._rail_t90.timeout.connect(self.refresh_rail)

    # ------------------------------------------------------------- plumbing
    def event(self, ev):
        result = super().event(ev)
        if ev.type() in (QEvent.Type.LayoutRequest, QEvent.Type.ChildAdded, QEvent.Type.ChildRemoved):
            # Guard: QWidget can dispatch events during super().__init__(),
            # before the timers exist.
            t0 = getattr(self, "_rail_t0", None)
            t90 = getattr(self, "_rail_t90", None)
            if t0 is not None and t90 is not None:
                t0.start()
                t90.start()
        return result

    def resizeEvent(self, ev):
        super().resizeEvent(ev)
        self.refresh_rail()

    def refresh_rail(self):
        """Cheap strip repaint: the rail band contains no child widgets."""
        if self.height() > 0:
            self.update(QRect(0, 0, GUTTER_W + 6, self.height()))
            return
        self.update()

    # -------------------------------------------------------------- painting
    def _collect_nodes(self):
        lay = self.layout()
        nodes = []
        if lay is None:
            return nodes
        for i in range(lay.count()):
            item = lay.itemAt(i)
            if item is None:
                continue
            w = item.widget()
            if w is None or w.isHidden() or w.width() <= 0 or w.height() <= 0:
                continue
            if w.property("cel_timeline") is False:
                continue
            y = w.y() + (18.0 if w.height() > 36 else w.height() / 2.0)
            nodes.append((float(y), getattr(w, "role", None)))
        nodes.sort(key=lambda n: n[0])
        return nodes

    # ------------------------------------------------------------- interaction
    def _scroll_to_y(self, y: float):
        scroll_area = self.parentWidget()
        while scroll_area and not hasattr(scroll_area, "verticalScrollBar"):
            scroll_area = scroll_area.parentWidget()
        if scroll_area:
            bar = scroll_area.verticalScrollBar()
            vp_h = scroll_area.viewport().height() if hasattr(scroll_area, "viewport") else 300
            target = int(y - vp_h / 2.0)
            target = max(bar.minimum(), min(bar.maximum(), target))
            bar.setValue(target)

    def mousePressEvent(self, ev):
        if ev.button() == Qt.MouseButton.LeftButton and ev.position().x() <= GUTTER_W + 8:
            self._dragging_rail = True
            self._scroll_to_y(ev.position().y())
            ev.accept()
            return
        super().mousePressEvent(ev)

    def mouseMoveEvent(self, ev):
        if getattr(self, "_dragging_rail", False) and (ev.buttons() & Qt.MouseButton.LeftButton):
            self._scroll_to_y(ev.position().y())
            ev.accept()
            return
        if ev.position().x() <= GUTTER_W + 8:
            self.setCursor(Qt.CursorShape.PointingHandCursor)
        else:
            self.setCursor(Qt.CursorShape.ArrowCursor)
        super().mouseMoveEvent(ev)

    def mouseReleaseEvent(self, ev):
        if ev.button() == Qt.MouseButton.LeftButton:
            self._dragging_rail = False
        super().mouseReleaseEvent(ev)

    def paintEvent(self, ev):
        nodes = self._collect_nodes()
        self._rail_nodes = nodes
        with QPainter(self) as p:
            if not nodes:
                return
            p.setRenderHint(QPainter.RenderHint.Antialiasing)
            y0, y1 = nodes[0][0], nodes[-1][0]
            if y1 - y0 > 1.0:
                grad = QLinearGradient(0.0, y0, 0.0, y1)
                grad.setColorAt(0.0, QColor(192, 132, 252, 60))
                grad.setColorAt(0.5, QColor(147, 51, 234, 170))
                grad.setColorAt(1.0, QColor(96, 165, 250, 60))
                p.setPen(QPen(QBrush(grad), 2.4, Qt.PenStyle.SolidLine, Qt.PenCapStyle.RoundCap))
                p.drawLine(QPointF(RAIL_X, y0), QPointF(RAIL_X, y1))
            for y, role in nodes:
                if role == "user":
                    core = QColor(_COLOR_USER)
                elif role == "assistant":
                    core = QColor(_COLOR_CEL)
                else:
                    core = QColor(_COLOR_OTHER)
                p.setPen(Qt.PenStyle.NoPen)
                p.setBrush(QColor(192, 132, 252, 45))
                p.drawEllipse(QPointF(RAIL_X, y), 7.5, 7.5)
                p.setBrush(core)
                p.drawEllipse(QPointF(RAIL_X, y), 4.4, 4.4)
                p.setBrush(QColor(255, 255, 255, 210))
                p.drawEllipse(QPointF(RAIL_X - 1.4, y - 1.4), 1.3, 1.3)

```

---

## `cellium/ui/chat/typewriter.py`

```python
"""Typewriter reveal for streaming chat replies.

Qt widget, additive: nothing in the existing bubble pipeline depends on it, so
it can be dropped in or left out per bubble.

Ported in spirit from `Typewriter` in the archived `Cerebellium Opus.py`, which
had no counterpart in Cellium. Pairs naturally with Cellium's existing token
streaming (`GenerationSignals.delta`).

Usage::

    tw = TypewriterEdit(self)
    tw.set_markup_streamed(html_fragment)   # call per delta chunk
    tw.finish()                              # snap to full text when done

Rendering rule: during streaming we append raw text so markdown never has to be
re-parsed mid-flight. `finish()` hands the complete string to an optional
`finalizer` (typically the bubble's real markdown renderer) exactly once.
"""

from __future__ import annotations

from PySide6.QtCore import Qt, QTimer, Signal, Property
from PySide6.QtGui import QTextCursor
from PySide6.QtWidgets import QTextEdit, QWidget, QVBoxLayout

__all__ = ["TypewriterEdit", "TypewriterController"]


class TypewriterEdit(QTextEdit):
    """Read-only text view that reveals appended text character by character.

    Emits ``reveal_finished`` when the queue drains, and ``char_revealed`` per
    character so a caller can drive an audio "tick" per glyph.
    """

    reveal_finished = Signal()

    def __init__(self, parent: QWidget | None = None,
                 cps: int = 90,
                 chunk: int = 3,
                 ticker=None):
        super().__init__(parent)
        self.setReadOnly(True)
        self.setUndoRedoEnabled(False)
        self._queue: list[str] = []
        self._cps = max(1, int(cps))
        self._chunk = max(1, int(chunk))
        self._ticker = ticker
        self._finished_fired = False
        self._timer = QTimer(self)
        self._timer.setInterval(15)
        self._timer.timeout.connect(self._tick)

    # ── configuration ────────────────────────────────────────────────────
    def set_speed(self, cps: int) -> None:
        self._cps = max(1, int(cps))

    def set_ticker(self, ticker) -> None:
        """``ticker`` is called with no args once per revealed glyph."""
        self._ticker = ticker

    @property
    def is_animating(self) -> bool:
        return self._timer.isActive() or bool(self._queue)

    # ── streaming ────────────────────────────────────────────────────────
    def set_markup_streamed(self, fragment: str) -> None:
        """Append a raw (unescaped) fragment and keep animating."""
        if not fragment:
            return
        self._queue.append(str(fragment))
        self._finished_fired = False
        if not self._timer.isActive():
            self._timer.start()

    def set_text_immediate(self, text: str) -> None:
        """Replace everything and show it at once (no animation)."""
        self._timer.stop()
        self._queue.clear()
        self._finished_fired = False
        self.setPlainText(str(text or ""))
        self._move_to_end()

    def reveal_all(self) -> None:
        """Flush the queue instantly, e.g. on scroll or user click."""
        if not self._queue:
            self._stop_and_fire()
            return
        pending = "".join(self._queue)
        self._queue.clear()
        self._timer.stop()
        self._append_raw(pending)

    def clear_all(self) -> None:
        self._timer.stop()
        self._queue.clear()
        self._finished_fired = False
        self.clear()

    # ── internals ────────────────────────────────────────────────────────
    def _append_raw(self, text: str) -> None:
        if not text:
            return
        self.moveCursor(QTextCursor.End)
        self.insertPlainText(text)
        self.ensureCursorVisible()

    def _move_to_end(self) -> None:
        self.moveCursor(QTextCursor.End)
        self.ensureCursorVisible()

    def _tick(self) -> None:
        if not self._queue:
            self._stop_and_fire()
            return
        # Pull a small slice from the head fragment; loop so long fragments
        # drain faster than the per-tick budget allows.
        budget = self._chunk
        while budget > 0 and self._queue:
            head = self._queue[0]
            if not head:
                self._queue.pop(0)
                continue
            take = head[:budget]
            self._queue[0] = head[budget:]
            self._append_raw(take)
            budget -= len(take)
            if self._ticker is not None:
                try:
                    self._ticker()
                except Exception:
                    self._ticker = None
        if not self._queue:
            self._stop_and_fire()

    def _stop_and_fire(self) -> None:
        self._timer.stop()
        if not self._finished_fired:
            self._finished_fired = True
            self.reveal_finished.emit()


class TypewriterController(QWidget):
    """Thin owner that keeps a TypewriterEdit sized to its container.

    Useful where a bare editor would fight the bubble's own layout.
    """

    def __init__(self, parent: QWidget | None = None, **kwargs):
        super().__init__(parent)
        self.edit = TypewriterEdit(self, **kwargs)
        lay = QVBoxLayout(self)
        lay.setContentsMargins(0, 0, 0, 0)
        lay.setSpacing(0)
        lay.addWidget(self.edit)
        self.reveal_finished = self.edit.reveal_finished

    # convenience passthrough
    def set_markup_streamed(self, fragment: str) -> None:
        self.edit.set_markup_streamed(fragment)

    def finish(self) -> None:
        self.edit.reveal_all()

    def set_text_immediate(self, text: str) -> None:
        self.edit.set_text_immediate(text)
```

---

