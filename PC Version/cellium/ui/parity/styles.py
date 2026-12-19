"""Shared dark liquid-glass styles for the v2612.19.0 parity pages."""

from __future__ import annotations

from PySide6.QtWidgets import QLabel, QPushButton, QWidget


CARD_STYLE = """
QFrame#parityCard {
    background: rgba(14, 10, 26, 0.82);
    border: 1.2px solid rgba(147, 51, 234, 0.34);
    border-radius: 18px;
}
"""

PANEL_STYLE = """
QFrame#parityPanel {
    background: rgba(9, 6, 18, 0.70);
    border: 1px solid rgba(140, 180, 255, 0.14);
    border-radius: 14px;
}
"""

INPUT_STYLE = """
QLineEdit, QTextEdit, QPlainTextEdit, QComboBox, QSpinBox {
    background: rgba(10, 7, 20, 0.86);
    color: #F8F4FF;
    border: 1.4px solid rgba(147, 51, 234, 0.62);
    border-radius: 10px;
    padding: 7px 10px;
    font-size: 12px;
    selection-background-color: #8A2BE2;
}
QLineEdit:focus, QTextEdit:focus, QPlainTextEdit:focus, QComboBox:focus, QSpinBox:focus {
    border: 1.6px solid #E879F9;
}
QComboBox::drop-down { border: none; width: 22px; }
QComboBox QAbstractItemView {
    background: rgba(18, 12, 32, 0.98);
    border: 1px solid #A855F7;
    color: #F0E6FF;
    selection-background-color: #8A2BE2;
}
"""

PRIMARY_BTN = """
QPushButton {
    background: qlineargradient(x1:0, y1:0, x2:1, y2:1, stop:0 #7C3AED, stop:1 #C084FC);
    color: #FFFFFF;
    border: 1.4px solid #E879F9;
    border-radius: 11px;
    padding: 8px 16px;
    font-size: 12px;
    font-weight: bold;
}
QPushButton:hover { background: #A855F7; }
QPushButton:disabled { background: rgba(120, 100, 150, 0.30); color: rgba(255,255,255,0.45); border-color: rgba(192,132,252,0.25); }
"""

GHOST_BTN = """
QPushButton {
    background: rgba(255, 255, 255, 0.055);
    color: #E9D5FF;
    border: 1.2px solid rgba(168, 85, 247, 0.50);
    border-radius: 10px;
    padding: 7px 13px;
    font-size: 12px;
    font-weight: 600;
}
QPushButton:hover { background: rgba(147, 51, 234, 0.30); color: #FFFFFF; border-color: #C084FC; }
QPushButton:disabled { color: rgba(233,213,255,0.35); border-color: rgba(168,85,247,0.20); }
"""

DANGER_BTN = """
QPushButton {
    background: rgba(239, 68, 68, 0.16);
    color: #FCA5A5;
    border: 1.2px solid rgba(239, 68, 68, 0.48);
    border-radius: 10px;
    padding: 7px 13px;
    font-size: 12px;
    font-weight: bold;
}
QPushButton:hover { background: rgba(239, 68, 68, 0.34); color: #FFFFFF; }
"""

SUCCESS_BTN = """
QPushButton {
    background: qlineargradient(x1:0, y1:0, x2:1, y2:0, stop:0 #059669, stop:1 #34D399);
    color: #FFFFFF;
    border: 1.4px solid #6EE7B7;
    border-radius: 11px;
    padding: 8px 16px;
    font-size: 12px;
    font-weight: bold;
}
QPushButton:hover { background: #10B981; }
QPushButton:disabled { background: rgba(52, 211, 153, 0.16); color: rgba(255,255,255,0.40); border-color: rgba(110,231,183,0.25); }
"""


def apply_input_style(root: QWidget) -> None:
    root.setStyleSheet((root.styleSheet() or "") + INPUT_STYLE)


def make_title(text: str, size: int = 20) -> QLabel:
    label = QLabel(text)
    label.setStyleSheet(
        f"font-size: {size}px; font-weight: 800; color: #F8F4FF; border: none; background: transparent;"
    )
    return label


def make_sub(text: str) -> QLabel:
    label = QLabel(text)
    label.setStyleSheet("font-size: 12px; color: #B9A6D8; border: none; background: transparent;")
    label.setWordWrap(True)
    return label


def style_button(btn: QPushButton, kind: str = "ghost") -> QPushButton:
    styles = {"primary": PRIMARY_BTN, "ghost": GHOST_BTN, "danger": DANGER_BTN, "success": SUCCESS_BTN}
    btn.setStyleSheet(styles.get(kind, GHOST_BTN))
    btn.setCursor(btn.cursor())
    try:
        from PySide6.QtCore import Qt
        btn.setCursor(Qt.CursorShape.PointingHandCursor)
    except Exception:
        pass
    return btn
