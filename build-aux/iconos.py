#!/usr/bin/env python3
"""Genera en res/drawable los iconos de la interfaz (Material Design Icons, los mismos que la web) y
las dos capas del logotipo. Hace falta haber instalado las dependencias de la web:

  build-aux/iconos.py
"""
import re
from pathlib import Path

ANDROID = Path(__file__).resolve().parent.parent
WEB = ANDROID.parent / "Web"
DRAWABLE = ANDROID / "app/src/main/res/drawable"
HEADER = '<?xml version="1.0" encoding="utf-8"?>\n<!-- Generado por build-aux/iconos.py: no editar a mano -->\n'

ICONS = {
    "add_photo": "mdiImagePlusOutline",
    "back": "mdiArrowLeft",
    "camera": "mdiCameraOutline",
    "check": "mdiCheck",
    "checklist": "mdiFormatListChecks",
    "clock": "mdiClockOutline",
    "close": "mdiClose",
    "cloud_off": "mdiCloudOffOutline",
    "cook": "mdiChefHat",
    "cooked": "mdiCalendarCheckOutline",
    "crop": "mdiCrop",
    "delete": "mdiDeleteOutline",
    "down": "mdiArrowDown",
    "drag": "mdiDragVertical",
    "duplicate": "mdiContentCopy",
    "edit": "mdiPencilOutline",
    "favorite": "mdiHeart",
    "favorite_outline": "mdiHeartOutline",
    "filter": "mdiTune",
    "forward": "mdiArrowRight",
    "group": "mdiFormatListGroup",
    "home": "mdiHome",
    "home_outline": "mdiHomeOutline",
    "history": "mdiHistory",
    "logout": "mdiLogout",
    "mic": "mdiMicrophoneOutline",
    "minus": "mdiMinus",
    "more": "mdiDotsVertical",
    "next": "mdiChevronRight",
    "note": "mdiNotePlusOutline",
    "open": "mdiOpenInNew",
    "paste": "mdiClipboardTextOutline",
    "pdf": "mdiFilePdfBox",
    "people": "mdiAccountGroupOutline",
    "person": "mdiAccount",
    "person_outline": "mdiAccountOutline",
    "plus": "mdiPlus",
    "previous": "mdiChevronLeft",
    "recipes": "mdiBookOpenPageVariant",
    "recipes_outline": "mdiBookOpenPageVariantOutline",
    "rotate": "mdiRotateRight",
    "scale": "mdiScaleBalance",
    "search": "mdiMagnify",
    "share": "mdiShareVariantOutline",
    "sort": "mdiSort",
    "star": "mdiStar",
    "star_outline": "mdiStarOutline",
    "sync": "mdiSync",
    "report": "mdiFlagOutline",
    "tag": "mdiTagOutline",
    "timer": "mdiTimerOutline",
    "up": "mdiArrowUp",
    "category_appetizer": "mdiCheese",
    "category_dessert": "mdiCupcake",
    "category_drink": "mdiGlassCocktail",
    "category_first_course": "mdiPasta",
    "category_fish": "mdiFish",
    "category_meat": "mdiFoodSteak",
    "category_other": "mdiSilverwareForkKnife",
    "category_sauce": "mdiPotMix",
    "category_side_dish": "mdiCarrot",
}
MIRRORED = {"back", "forward", "logout", "next", "open", "previous"}


def vector(size: int, viewport: int, body: str, extra: str = "") -> str:
    return (
        f'{HEADER}<vector xmlns:android="http://schemas.android.com/apk/res/android"{extra}\n'
        f'  android:width="{size}dp"\n  android:height="{size}dp"\n'
        f'  android:viewportWidth="{viewport}"\n  android:viewportHeight="{viewport}">\n{body}</vector>\n'
    )


def icons() -> None:
    source = (WEB / "node_modules/@mdi/js/mdi.js").read_text()
    for name, key in ICONS.items():
        path = re.search(rf'\b{key}\s*=\s*"([^"]+)"', source).group(1)
        mirrored = '\n  android:autoMirrored="true"' if name in MIRRORED else ""
        body = f'  <path\n    android:fillColor="#FF000000"\n    android:pathData="{path}" />\n'
        (DRAWABLE / f"ic_{name}.xml").write_text(vector(24, 24, body, mirrored))


def logo() -> None:
    svg = (WEB.parent / "marca/emblema-a-sangre.svg").read_text()
    stops = "".join(
        f'          <item android:offset="{offset}" android:color="{color}" />\n'
        for offset, color in re.findall(r'<stop offset="([\d.]+)" stop-color="(#\w+)"', svg)
    )
    metal = (
        '      <aapt:attr name="android:fillColor">\n        <gradient android:type="linear" android:startX="6" '
        f'android:startY="6" android:endX="26" android:endY="26">\n{stops}        </gradient>\n      </aapt:attr>\n'
    )
    color, mono = [], []
    for attributes in re.findall(r"<path ([^>]+)/>", svg):
        get = dict(re.findall(r'([\w-]+)="([^"]+)"', attributes)).get
        path = f'      android:pathData="{get("d")}"'
        if get("stroke"):
            stroke = f'      android:strokeWidth="{get("stroke-width")}"\n      android:strokeLineCap="round"\n{path} />\n'
            color.append(f'    <path\n      android:strokeColor="{get("stroke")}"\n{stroke}')
            # En una sola tinta no hay azul para los nervios ni para separar el tallo
            if get("stroke") != "#14388b":
                mono.append(f'    <path\n      android:strokeColor="#FF000000"\n{stroke}')
        else:
            color.append(f'    <path\n      android:fillType="evenOdd"\n{path}>\n{metal}    </path>\n')
            mono.append(f'    <path\n      android:fillColor="#FF000000"\n      android:fillType="evenOdd"\n{path} />\n')
    # De los 108 dp de la capa se ven, como poco, los 66 del centro: el dibujo ocupa unos 58
    group = '  <group\n    android:scaleX="2.2"\n    android:scaleY="2.2"\n    android:translateX="18.8"\n    android:translateY="18.8">\n'
    aapt = '\n  xmlns:aapt="http://schemas.android.com/aapt"'
    for name, paths, extra in (("foreground", color, aapt), ("monochrome", mono, "")):
        body = f'{group}{"".join(paths)}  </group>\n'
        (DRAWABLE / f"ic_launcher_{name}.xml").write_text(vector(108, 108, body, extra))
    # El de los avisos, que va a 24 dp y sin margen de recorte
    group = '  <group\n    android:scaleX="0.82"\n    android:scaleY="0.82"\n    android:translateX="-1.12"\n    android:translateY="-1.45">\n'
    (DRAWABLE / "ic_notification.xml").write_text(vector(24, 24, f'{group}{"".join(mono)}  </group>\n'))


icons()
logo()
print(f"{len(ICONS)} iconos y el logotipo")
