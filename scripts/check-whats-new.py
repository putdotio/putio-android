#!/usr/bin/env python3
"""Check each Google Play What's new file for notes Play rejects: blank, or over 500 characters.

Usage: scripts/check-whats-new.py [play/whats-new]
"""

import pathlib
import sys

LIMIT = 500


def problems(directory):
    for path in sorted(pathlib.Path(directory).glob("*/en-US.txt")):
        notes = path.read_text(encoding="utf-8").strip()
        if not notes:
            yield f"{path}: blank"
        elif len(notes) > LIMIT:
            yield f"{path}: {len(notes)} characters after trimming, Play allows {LIMIT}"


def main(directory):
    found = list(problems(directory))
    for problem in found:
        print(problem, file=sys.stderr)
    return 1 if found else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1] if len(sys.argv) > 1 else "play/whats-new"))
