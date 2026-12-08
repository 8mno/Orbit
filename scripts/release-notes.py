#!/usr/bin/env python3
"""Builds the release description from the merged pull requests since the previous release.

A pull request describes itself for users with two optional sections in its description:

    ### What's new
    - Plain-language bullet about something you can now do.
    ### Fixes
    - Plain-language bullet about something that now works.

Pull requests without those sections contribute their title. Usage:
    release-notes.py <owner/repo> <previous tag or empty> <commit sha> <version>
"""
import json
import re
import subprocess
import sys

MAX_BULLETS = 20


def gh_json(path):
    out = subprocess.run(["gh", "api", path], capture_output=True, text=True, check=True).stdout
    return json.loads(out)


def pull_number(subject):
    match = re.search(r"\(#(\d+)\)\s*$", subject)
    return int(match.group(1)) if match else None


def clean_title(title):
    return re.sub(r"\s*\(#\d+\)\s*$", "", title).strip()


def sections(body):
    """Maps 'new' and 'fixes' to the bullets under the matching headings of a pull request description."""
    found = {"new": [], "fixes": []}
    current = None
    for raw in (body or "").splitlines():
        line = raw.strip()
        heading = re.match(r"^#{2,4}\s*(.+?)\s*$", line)
        if heading:
            name = heading.group(1).lower().rstrip(":")
            if name in ("what's new", "whats new", "new"):
                current = "new"
            elif name in ("fixes", "fixed", "bug fixes"):
                current = "fixes"
            else:
                current = None
            continue
        if current and line[:2] in ("- ", "* "):
            text = line[2:].strip()
            if text:
                found[current].append(text)
    return found


def build_notes(entries, version, sha):
    """entries: list of (title, body) pairs, oldest first."""
    new, fixes = [], []
    for title, body in entries:
        parts = sections(body)
        if parts["new"] or parts["fixes"]:
            new += parts["new"]
            fixes += parts["fixes"]
        elif title:
            new.append(clean_title(title))
    seen = set()

    def unique(items):
        result = []
        for item in items:
            if item.lower() not in seen:
                seen.add(item.lower())
                result.append(item)
        return result[:MAX_BULLETS]

    new, fixes = unique(new), unique(fixes)
    lines = []
    if new:
        lines += ["## What's new", ""] + ["- " + item for item in new] + [""]
    if fixes:
        lines += ["## Fixes", ""] + ["- " + item for item in fixes] + [""]
    if not new and not fixes:
        lines += ["## What's new", "", "- Small improvements and fixes.", ""]
    lines.append(
        "Commit {}. Orbit {} installs from Orbit's own update check; SHA256SUMS lets the apps verify each download.".format(sha[:7], version)
    )
    return "\n".join(lines) + "\n"


def main():
    repo, previous, sha, version = sys.argv[1:5]
    entries = []
    if previous:
        commits = gh_json("repos/{}/compare/{}...{}".format(repo, previous, sha))["commits"]
        for commit in commits:
            subject = commit["commit"]["message"].split("\n")[0]
            if subject.startswith("Merge"):
                continue
            number = pull_number(subject)
            if number:
                pull = gh_json("repos/{}/pulls/{}".format(repo, number))
                entries.append((pull.get("title") or subject, pull.get("body") or ""))
            else:
                entries.append((subject, ""))
    sys.stdout.write(build_notes(entries, version, sha))


if __name__ == "__main__":
    main()
