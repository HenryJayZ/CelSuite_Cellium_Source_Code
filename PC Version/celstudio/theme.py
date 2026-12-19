"""CelStudio design tokens + the single application stylesheet."""

from __future__ import annotations

from string import Template

ACCENT = "#59E1FF"
ACCENT2 = "#8B7CFF"
PINK = "#FF7AD9"
MINT = "#5CFFC4"
AMBER = "#FFC46B"
DANGER = "#FF6B8B"
TEXT = "#EAF2FF"
MUTED = "#8FA3C8"
DIM = "#5C6E90"

_QSS = Template(
    """
* {
    color: $text;
    font-family: "Noto Sans";
    font-size: 10pt;
    selection-background-color: rgba(89,225,255,0.28);
}
QWidget { background: transparent; }
QMainWindow, QDialog { background: #070A12; }
QLabel { background: transparent; }
QLabel#brand { font-size: 18pt; font-weight: 800; letter-spacing: 0.2px; }
QLabel#brandSub { color: $muted; font-size: 7.6pt; font-weight: 600; letter-spacing: 1.8px; }
QLabel#h1 { font-size: 23pt; font-weight: 800; }
QLabel#h2 { font-size: 13pt; font-weight: 700; }
QLabel#sub { color: $muted; font-size: 10pt; }
QLabel#caption { color: $dim; font-size: 8.8pt; }
QLabel#mono { font-family: "DejaVu Sans Mono"; font-size: 9pt; color: #C9DBFF; }
QLabel#bigTimer { font-family: "DejaVu Sans Mono"; font-size: 30pt; font-weight: 700;
                  color: $accent; letter-spacing: 3px; }
QLabel#dashTimer { font-family: "DejaVu Sans Mono"; font-size: 21pt; font-weight: 700;
                   color: #EAF7FF; letter-spacing: 2px; }
QLabel#pill { border-radius: 10px; padding: 4px 11px; font-size: 8pt; font-weight: 800;
              letter-spacing: 1.4px; }
QLabel#pill[tone="ok"] { background: rgba(92,255,196,0.11); color: $mint;
                         border: 1px solid rgba(92,255,196,0.34); }
QLabel#pill[tone="idle"] { background: rgba(143,163,200,0.10); color: $muted;
                           border: 1px solid rgba(143,163,200,0.24); }
QLabel#pill[tone="warn"] { background: rgba(255,196,107,0.10); color: $amber;
                           border: 1px solid rgba(255,196,107,0.32); }
QLabel#pill[tone="error"] { background: rgba(255,107,139,0.11); color: $danger;
                            border: 1px solid rgba(255,107,139,0.34); }
QLabel#pill[tone="busy"] { background: rgba(139,124,255,0.14); color: #C9BEFF;
                           border: 1px solid rgba(139,124,255,0.38); }
QLabel#toast { background: rgba(10,16,30,0.96); border: 1px solid rgba(92,255,196,0.38);
               border-radius: 14px; padding: 12px 20px; font-weight: 700; color: $text; }
QLabel#toast[tone="error"] { border-color: rgba(255,107,139,0.55); color: #FFC2CF; }
QLabel#toast[tone="warn"] { border-color: rgba(255,196,107,0.55); color: #FFE6C2; }
QLabel#toast[tone="info"] { border-color: rgba(89,225,255,0.45); }

QFrame#glass { background: rgba(13,19,34,$alpha);
               border: 1px solid rgba(140,180,255,0.13);
               border-radius: 22px; }
QFrame#soft { background: rgba(6,10,20,0.34);
              border: 1px solid rgba(140,180,255,0.08);
              border-radius: 16px; }
QFrame#divider { background: rgba(140,180,255,0.12); max-height: 1px; border: none; }

QPushButton { border: none; border-radius: 12px; padding: 10px 16px;
              background: transparent; color: $text; font-weight: 600; }
QPushButton:hover { background: rgba(140,180,255,0.08); }
QPushButton:pressed { background: rgba(140,180,255,0.14); }
QPushButton#primary {
    background: qlineargradient(x1:0, y1:0, x2:1, y2:0,
        stop:0 $accent, stop:0.55 $accent2, stop:1 $pink);
    color: #06101C; font-weight: 800; font-size: 11pt;
    padding: 14px 22px; border-radius: 15px;
}
QPushButton#primary:hover { background: qlineargradient(x1:0, y1:0, x2:1, y2:0,
        stop:0 #8BEDFF, stop:0.55 #A99BFF, stop:1 #FF9EE3); }
QPushButton#primary:disabled { background: rgba(120,140,180,0.16);
        color: rgba(200,215,240,0.40); }
QPushButton#ghost { background: rgba(140,180,255,0.06);
        border: 1px solid rgba(140,180,255,0.16); color: #C9DBFF; }
QPushButton#ghost:hover { background: rgba(140,180,255,0.12); }
QPushButton#tiny { background: rgba(140,180,255,0.06);
        border: 1px solid rgba(140,180,255,0.16); color: #C9DBFF;
        border-radius: 9px; padding: 5px 10px; font-size: 8.5pt; font-weight: 700; }
QPushButton#tiny:hover { background: rgba(140,180,255,0.13); }
QPushButton#accentTiny { background: rgba(89,225,255,0.14);
        border: 1px solid rgba(89,225,255,0.42); color: #EAF7FF;
        border-radius: 9px; padding: 5px 11px; font-size: 8.5pt; font-weight: 700; }
QPushButton#accentTiny:hover { background: rgba(89,225,255,0.24); }
QPushButton#accentTiny:disabled { background: rgba(140,180,255,0.05);
        border-color: rgba(140,180,255,0.14); color: rgba(200,215,240,0.38); }
QPushButton#danger { background: rgba(255,107,139,0.08);
        border: 1px solid rgba(255,107,139,0.28); color: #FFB6C6; }
QPushButton#danger:hover { background: rgba(255,107,139,0.15); }
QPushButton#nav { text-align: left; padding: 9px 14px; border-radius: 12px;
        color: $muted; font-weight: 600; }
QPushButton#nav:hover { color: $text; background: rgba(140,180,255,0.07); }
QPushButton#nav:checked { color: #EAF7FF; background: rgba(89,225,255,0.11);
        border: 1px solid rgba(89,225,255,0.20);
        border-left: 3px solid $accent; padding-left: 12px; }
QLabel#crumbSep { color: rgba(140,180,255,0.45); font-size: 10.5pt; padding: 0px 1px; }
QPushButton#segment { background: rgba(140,180,255,0.05);
        border: 1px solid rgba(140,180,255,0.10); border-radius: 12px;
        padding: 10px 8px; color: $muted; font-weight: 700; font-size: 9pt; }
QPushButton#segment:hover { color: $text; background: rgba(140,180,255,0.10); }
QPushButton#segment:checked { color: #071019;
        background: qlineargradient(x1:0, y1:0, x2:1, y2:0,
            stop:0 $accent, stop:1 $accent2);
        border: 1px solid rgba(89,225,255,0.5); }
QPushButton#segment:disabled { color: rgba(200,215,240,0.35); }

QLineEdit, QComboBox, QSpinBox {
    background: rgba(4,8,16,0.42);
    border: 1px solid rgba(140,180,255,0.14);
    border-radius: 11px; padding: 9px 12px; color: $text;
}
QLineEdit:focus, QComboBox:focus { border: 1px solid rgba(89,225,255,0.50); }
QComboBox::drop-down { border: none; width: 26px; }
QComboBox QAbstractItemView {
    background: #0B1220; border: 1px solid rgba(140,180,255,0.18);
    selection-background-color: rgba(89,225,255,0.18); color: $text;
    padding: 4px; outline: none;
}

QSlider::groove:horizontal { height: 5px; background: rgba(140,180,255,0.15);
                             border-radius: 3px; }
QSlider::handle:horizontal { width: 18px; height: 18px; margin: -7px 0;
                             border-radius: 9px; background: $accent; }
QSlider::sub-page:horizontal { border-radius: 3px;
    background: qlineargradient(x1:0, y1:0, x2:1, y2:0,
        stop:0 $accent, stop:1 $accent2); }

QPlainTextEdit#console {
    background: rgba(3,7,14,0.58);
    border: 1px solid rgba(140,180,255,0.10);
    border-radius: 14px;
    font-family: "DejaVu Sans Mono";
    font-size: 9pt;
    color: #CFE2FF;
    padding: 10px;
}

QScrollArea { border: none; background: transparent; }
QScrollArea > QWidget > QWidget { background: transparent; }
QScrollBar:vertical { background: transparent; width: 10px; margin: 2px; }
QScrollBar::handle:vertical { background: rgba(140,180,255,0.22);
                              border-radius: 5px; min-height: 30px; }
QScrollBar::handle:vertical:hover { background: rgba(140,180,255,0.36); }
QScrollBar::add-line:vertical, QScrollBar::sub-line:vertical { height: 0; }
QScrollBar:horizontal { background: transparent; height: 10px; }
QScrollBar::handle:horizontal { background: rgba(140,180,255,0.22);
                               border-radius: 5px; min-width: 30px; }
QScrollBar::add-line:horizontal, QScrollBar::sub-line:horizontal { width: 0; }

QCheckBox { color: $text; spacing: 8px; }
QCheckBox::indicator { width: 18px; height: 18px; border-radius: 5px;
    border: 1px solid rgba(140,180,255,0.30); background: rgba(4,8,16,0.4); }
QCheckBox::indicator:checked { background: $accent; border: 1px solid $accent; }

QMessageBox { background: #0B1220; }
QMessageBox QLabel { color: $text; }
QToolTip { background: #0E1628; color: $text; border: 1px solid rgba(140,180,255,0.20);
           padding: 6px; border-radius: 8px; }

QFrame#dropzone {
    background: rgba(89,225,255,0.05);
    border: 1px dashed rgba(140,180,255,0.32);
    border-radius: 14px;
}
QFrame#dropzone[hot="true"] {
    background: rgba(89,225,255,0.16);
    border: 1px dashed rgba(89,225,255,0.85);
}
QLabel#dropTitle { font-family: "DejaVu Sans Mono"; font-size: 9.6pt; font-weight: 700;
                   color: #CFF4FF; letter-spacing: 0.6px; }
QLabel#dropHint { color: $dim; font-size: 8.2pt; }
QLabel#dropStatus { color: $mint; font-size: 8.2pt; font-weight: 600; }
QLabel#dropStatus[tone="error"] { color: $danger; }
QPushButton#dropPlus {
    background: rgba(140,180,255,0.10);
    border: 1px solid rgba(140,180,255,0.18);
    border-radius: 11px; padding: 0px; color: #DCEBFF;
    font-size: 11pt; font-weight: 800;
}
QPushButton#dropPlus:hover { background: rgba(89,225,255,0.24);
                             border-color: rgba(89,225,255,0.55); }
QPushButton#dropPlus::menu-indicator { image: none; width: 0px; height: 0px; }
QProgressBar#upload { background: rgba(140,180,255,0.14); border: none; border-radius: 3px; }
QProgressBar#upload::chunk { border-radius: 3px;
    background: qlineargradient(x1:0, y1:0, x2:1, y2:0,
        stop:0 $accent, stop:1 $mint); }
QMenu { background: #0B1220; border: 1px solid rgba(140,180,255,0.18); padding: 5px; }
QMenu::item { padding: 6px 20px; border-radius: 7px; color: $text; }
QMenu::item:selected { background: rgba(89,225,255,0.18); }

QPushButton#crumb {
    background: transparent; border: none; padding: 3px 7px; border-radius: 7px;
    color: $muted; font-family: "DejaVu Sans Mono"; font-size: 9pt;
}
QPushButton#crumb:hover { color: $text; background: rgba(140,180,255,0.10); }
QPushButton#crumbLast {
    background: rgba(89,225,255,0.10); border: 1px solid rgba(89,225,255,0.22);
    padding: 3px 8px; border-radius: 7px; color: #EAF7FF;
    font-family: "DejaVu Sans Mono"; font-size: 9.2pt; font-weight: 700;
}
QPushButton#crumbLast:hover { background: rgba(89,225,255,0.20); }

QTreeView#files {
    background: rgba(4,8,16,0.56);
    border: 1px solid rgba(140,180,255,0.12);
    border-radius: 12px;
    padding: 4px;
    alternate-background-color: rgba(140,180,255,0.028);
    outline: none;
}
QTreeView#files[hot="true"] {
    border: 1px dashed rgba(89,225,255,0.80);
    background: rgba(89,225,255,0.10);
}
QTreeView#files::item { padding: 7px 4px; border-radius: 7px; }
QTreeView#files::item:hover { background: rgba(140,180,255,0.08); }
QTreeView#files::item:selected { background: rgba(89,225,255,0.20); color: #EAF7FF; }
QHeaderView::section {
    background: transparent; color: $dim; border: none;
    padding: 6px 6px; font-size: 8.4pt; font-weight: 800; letter-spacing: 0.4px;
}

QPlainTextEdit#editor {
    background: rgba(3,7,14,0.58);
    border: 1px solid rgba(140,180,255,0.10);
    border-radius: 12px;
    font-family: "DejaVu Sans Mono"; font-size: 9pt; color: #CFE2FF;
    padding: 10px;
}
QLabel#notice { color: $dim; font-size: 10pt; padding: 24px; }

QTextBrowser#transcript {
    background: rgba(4,8,16,0.50);
    border: 1px solid rgba(140,180,255,0.10);
    border-radius: 12px;
    padding: 12px;
    selection-background-color: rgba(89,225,255,0.30);
}

QListWidget#git {
    background: rgba(4,8,16,0.56);
    border: 1px solid rgba(140,180,255,0.12);
    border-radius: 12px;
    padding: 4px;
    alternate-background-color: rgba(140,180,255,0.028);
    outline: none;
    font-family: "DejaVu Sans Mono";
    font-size: 8.8pt;
}
QListWidget#git::item { padding: 6px 6px; border-radius: 7px; }
QListWidget#git::item:hover { background: rgba(140,180,255,0.08); }
QListWidget#git::item:selected { background: rgba(89,225,255,0.20); color: #EAF7FF; }

QLabel#fillNet {
    background: rgba(8, 14, 26, 0.70);
    border: 1px solid rgba(89, 225, 255, 0.30);
    border-radius: 13px;
    padding: 6px 13px;
    color: #BFE9FF;
    font-family: "DejaVu Sans Mono";
    font-size: 9pt;
}

QPushButton#exitFocus {
    background: rgba(10,16,30,0.88);
    border: 1px solid rgba(89,225,255,0.45);
    border-radius: 15px; padding: 8px 16px; color: #DCF6FF;
    font-size: 8.8pt; font-weight: 800;
}
QPushButton#exitFocus:hover { background: rgba(89,225,255,0.22); }

QPushButton#fillPause {
    background: rgba(10,16,30,0.88);
    border: 1px solid rgba(89,225,255,0.45);
    border-radius: 15px; padding: 8px 16px; color: #DCF6FF;
    font-size: 8.8pt; font-weight: 800;
}
QPushButton#fillPause:hover { background: rgba(89,225,255,0.22); }
QPushButton#fillPause:disabled { color: rgba(191,233,255,0.40); border-color: rgba(89,225,255,0.18); }

QFrame#focus { background: rgba(4,7,14,0.96); border: none; border-radius: 0px; }

QWidget#focusDock {
    background: rgba(8, 14, 28, 0.88);
    border: 1px solid rgba(89, 225, 255, 0.34);
    border-radius: 18px;
}
QPushButton#focusDockToggle {
    background: rgba(89, 225, 255, 0.12);
    border: 1px solid rgba(89, 225, 255, 0.42);
    border-radius: 14px;
    color: #EAF7FF;
    font-family: "DejaVu Sans Mono";
    font-size: 11pt;
    font-weight: 800;
    padding: 0px;
}
QPushButton#focusDockToggle:hover {
    background: rgba(89, 225, 255, 0.28);
    border-color: rgba(89, 225, 255, 0.80);
}
QLabel#focusGrip {
    color: rgba(191, 233, 255, 0.68);
    font-family: "DejaVu Sans Mono";
    font-size: 11pt;
    font-weight: 800;
    background: transparent;
    border: none;
}
QPushButton#focusNavBtn {
    background: rgba(8, 14, 28, 0.88);
    border: 1px solid rgba(89, 225, 255, 0.45);
    border-radius: 19px;
    color: #EAF7FF;
    font-size: 14pt;
    font-weight: 800;
    padding: 0px;
}
QPushButton#focusNavBtn:hover {
    background: rgba(89, 225, 255, 0.24);
    border-color: rgba(89, 225, 255, 0.85);
}
"""
)


def build_qss(glass: float = 0.55) -> str:
    alpha = max(0.18, min(0.92, float(glass)))
    return _QSS.substitute(
        text=TEXT,
        muted=MUTED,
        dim=DIM,
        accent=ACCENT,
        accent2=ACCENT2,
        pink=PINK,
        mint=MINT,
        amber=AMBER,
        danger=DANGER,
        alpha=f"{alpha:.2f}",
    )
