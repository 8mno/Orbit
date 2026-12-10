#!/usr/bin/env python3
"""Writes the release version into the Windows window's source before it is packaged."""

import pathlib
import re
import sys

path = pathlib.Path(__file__).resolve().parent.parent / "desktop" / "windows" / "orbit-win.py"
text = path.read_text(encoding="utf-8")
updated, count = re.subn(r'^VERSION = "[^"]*"', 'VERSION = "%s"' % sys.argv[1], text, count=1, flags=re.M)
if count != 1:
    sys.exit("VERSION line not found")
path.write_text(updated, encoding="utf-8")
