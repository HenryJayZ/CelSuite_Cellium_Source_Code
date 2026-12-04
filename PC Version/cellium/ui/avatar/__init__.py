"""Avatar subsystem for Cellium.

Recovers the Cerebellium companion: expression data, a procedural
style-modifier generator, and a Qt renderer.

    from cellium.ui.avatar import AvatarLibrary, AvatarView

    lib = AvatarLibrary()            # loads Anim/<Gender>/*.json
    lib.matrix_report()              # coverage of the base x modifier grid

    view = AvatarView(expression=lib.get("Female", "Happy"))
    view.blink_now()

The library ships with the 728 expressions recovered from the archived
``Cerebellium Opus.py`` base85 payload. :meth:`AvatarLibrary.complete_matrix`
fills the unused style-modifier combinations procedurally.
"""

from .schema import (
    CANONICAL_H,
    CANONICAL_W,
    KINDS,
    MAX_POINTS,
    STYLE_MODIFIERS,
    AvatarError,
    AvatarExpression,
    AvatarPoint,
)
from .library import ANIM_ROOT, GENDERS, AvatarLibrary
from .variants import VARIANT_TRANSFORMS, apply_modifier, available_modifiers
from .widget import AVATAR_PALETTE, AvatarView
from .pet import (
    MOODS,
    CompanionStage,
    FloatingPetWindow,
    PetGrip,
    SpeechBubble,
)
from .studio import AvatarStage, AvatarStudioWidget

__all__ = [
    "ANIM_ROOT",
    "AVATAR_PALETTE",
    "AvatarError",
    "AvatarExpression",
    "AvatarLibrary",
    "AvatarPoint",
    "AvatarStage",
    "AvatarStudioWidget",
    "AvatarView",
    "CANONICAL_H",
    "CANONICAL_W",
    "CompanionStage",
    "FloatingPetWindow",
    "GENDERS",
    "KINDS",
    "MAX_POINTS",
    "MOODS",
    "PetGrip",
    "STYLE_MODIFIERS",
    "SpeechBubble",
    "VARIANT_TRANSFORMS",
    "apply_modifier",
    "available_modifiers",
]
