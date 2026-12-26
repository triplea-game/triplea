#!/usr/bin/env python3
"""Labels pull requests by area, type and size, from their changed files and title.

The website's release notes are generated from these labels, and they make PRs easier to filter
for review. A label that a person added or removed is never touched.

Usage:
    label_prs.py --repo OWNER/NAME [--dry-run] PR_NUMBER...
    label_prs.py --repo OWNER/NAME [--dry-run] --since YYYY-MM-DD

'--since' labels every open PR, plus every PR merged on or after that date. Outside of the workflow,
use '--dry-run': labels set from a personal account count as set by hand.
"""
import argparse
import json
import re
import subprocess
import time
from urllib.parse import quote

# A path can match several areas. Keep these in step with the package layout.
AREAS = {
    "AI": r"/triplea/ai/|^game-app/ai/",
    "Battle Calc": r"/odds/calculator/|^game-app/battle-calc-core/",
    "Game Rules": r"/triplea/delegate/|/triplea/attachments/|/engine/delegate/|/triplea/util/",
    "UI": r"^game-app/game-headed/.*/(ui|image|swing|settings|lookandfeel)/"
    r"|^lib/swing-lib/|/triplea/ui/|/strategy/ui/|/sound/|/error/reporting/",
    "Network & Lobby": r"/strategy/net/|/lobby/|/posted/|/engine/(chat|message|random|vault)/"
    r"|/framework/network/|/startup/(login|mc)/|^game-app/game-(relay-server|headless)/"
    r"|^http-clients/|^lib/(websocket|feign)",
    "Maps": r"/framework/map/|/gameparser/|/tools/(map|util)/|^game-app/map-data/|^lib/xml-reader/"
    r"|^docs/map-making/",
    "Saves & History": r"/history/|/History[^/]*$|/framework/save/|/data/(serializer|export)/"
    r"|/GameDataManager",
    "Build": r"^\.|^gradle|^scripts/|\.gradle\.kts$|^(verify|format|Justfile|mise\.toml)$",
    "Docs": r"^docs/|\.md$",
}
TESTS_ONLY = "Tests only"
NO_TESTS = "No Tests"
HIGHLIGHT = "Highlight"

# Most of the area labels at once say nothing, so a more sweeping change gets none. 'Build' and
# 'Docs' don't count: they come along with changes of every kind.
MAX_AREAS = 4

TEST_PATH = re.compile(r"/src/(test|testFixtures)/|^lib/test-common/|^game-app/smoke-testing/")
PRODUCTION_CODE = re.compile(r"/src/main/.*\.java$")

TYPE_BY_TITLE_PREFIX = {
    "feat": "Feature",
    "feature": "Feature",
    "fix": "Fix",
    "perf": "Performance",
    **dict.fromkeys(
        ["refactor", "test", "docs", "style", "build", "ci", "task", "chore"], "Internal"
    ),
}
TYPES = {"Feature", "Fix", "Performance", "Internal"}
SIZES = {"S", "M", "L"}

# name -> (color, description), used to create the labels a repository doesn't have yet.
LABELS = {
    **{area: ("c5def5", f"Area: {area}") for area in AREAS},
    TESTS_ONLY: ("c5def5", "Changes nothing but tests"),
    "Feature": ("0e8a16", "Release notes: something new for players or map makers"),
    "Fix": ("1d76db", "Release notes: a bug fix"),
    "Performance": ("5319e7", "Release notes: makes something faster or lighter"),
    "Internal": ("ededed", "Left out of the release notes"),
    HIGHLIGHT: ("fbca04", "Set by hand: goes to the top of the release notes"),
    "S": ("f9f9f9", "Up to 50 changed lines of production Java"),
    "M": ("fef2c0", "51 to 250 changed lines of production Java"),
    "L": ("f9d0c4", "Over 250 changed lines of production Java"),
    NO_TESTS: ("e99695", "Over 50 changed lines of production Java, and no test touched"),
}
AUTOMATIC = set(LABELS) - {HIGHLIGHT}


def areas_of(paths):
    shipped = [path for path in paths if not TEST_PATH.search(path)]
    if paths and not shipped:
        return {TESTS_ONLY}
    areas = {area for area, rule in AREAS.items() if any(re.search(rule, p) for p in shipped)}
    return areas if len(areas - {"Build", "Docs"}) <= MAX_AREAS else set()


def is_internal_path(path):
    return bool(
        TEST_PATH.search(path) or re.search(AREAS["Build"], path) or re.search(AREAS["Docs"], path)
    )


def type_of(title, paths):
    """Returns None when neither the files nor the title settle it."""
    if paths and all(is_internal_path(path) for path in paths):
        return "Internal"
    prefix = re.match(r"(\w+)\s*(\([^)]*\))?!?\s*[:/]", title)
    if prefix and prefix[1].lower() in TYPE_BY_TITLE_PREFIX:
        return TYPE_BY_TITLE_PREFIX[prefix[1].lower()]
    return "Fix" if re.match(r"fix(es|ed)?\b", title, re.IGNORECASE) else None


def size_of(production_lines):
    if production_lines == 0:
        return None
    if production_lines <= 50:
        return "S"
    return "M" if production_lines <= 250 else "L"


def labels_for(title, files):
    """'files' maps each changed path to its number of added plus deleted lines."""
    production_lines = sum(
        lines
        for path, lines in files.items()
        if PRODUCTION_CODE.search(path) and not TEST_PATH.search(path)
    )
    labels = areas_of(files) | {type_of(title, files), size_of(production_lines)}
    if production_lines > 50 and not any(TEST_PATH.search(path) for path in files):
        labels.add(NO_TESTS)
    return labels - {None}


def plan_changes(wanted, current, set_by_hand):
    """Returns the labels to add and the labels to remove."""
    for group in (TYPES, SIZES):
        # Only one type and one size make sense, so one chosen by hand replaces the automatic one.
        if group & current & set_by_hand:
            wanted = wanted - group
    return wanted - current - set_by_hand, (current & AUTOMATIC) - wanted - set_by_hand


def labels_set_by_hand(events):
    """'events' are (label, actor) pairs, oldest first; the last one per label decides."""
    last_actor = dict(events)
    return {label for label, actor in last_actor.items() if actor != "github-actions"}


FILES = "pageInfo { hasNextPage endCursor } nodes { path additions deletions }"
LABEL_EVENT = "actor { login } label { name }"
PULL_REQUEST = f"""
    number
    title
    files(first: 100) {{ {FILES} }}
    labels(first: 100) {{ nodes {{ name }} }}
    timelineItems(last: 100, itemTypes: [LABELED_EVENT, UNLABELED_EVENT]) {{
      nodes {{
        ... on LabeledEvent {{ {LABEL_EVENT} }}
        ... on UnlabeledEvent {{ {LABEL_EVENT} }}
      }}
    }}
"""


def gh(*args):
    return subprocess.run(
        ["gh", "api", *args], check=True, stdout=subprocess.PIPE, encoding="utf-8"
    ).stdout


def graphql(query, **variables):
    args = [arg for name, value in variables.items() for arg in ("-F", f"{name}={value}")]
    return json.loads(gh("graphql", "-f", f"query={query}", *args))["data"]


def fetch_pull_request(repo, number):
    owner, name = repo.split("/")
    query = f"""query($owner: String!, $name: String!, $number: Int!) {{
      repository(owner: $owner, name: $name) {{
        pullRequest(number: $number) {{ {PULL_REQUEST} }}
      }}
    }}"""
    return graphql(query, owner=owner, name=name, number=number)["repository"]["pullRequest"]


def search_pull_requests(repo, terms):
    """Yields the numbers of the PRs that match."""
    query = """query($search: String!, $after: String) {
      search(type: ISSUE, query: $search, first: 100, after: $after) {
        issueCount
        pageInfo { hasNextPage endCursor }
        nodes { ... on PullRequest { number } }
      }
    }"""
    page = {"search": f"repo:{repo} is:pr {terms}"}
    while True:
        result = graphql(query, **page)["search"]
        # GitHub never returns more than 1000 results, and doesn't say so.
        if result["issueCount"] > 1000:
            raise SystemExit(f"'{terms}' matches {result['issueCount']} PRs; use a later date")
        yield from (pull_request["number"] for pull_request in result["nodes"])
        if not result["pageInfo"]["hasNextPage"]:
            return
        page["after"] = result["pageInfo"]["endCursor"]


def changed_files(repo, pull_request):
    owner, name = repo.split("/")
    query = f"""query($owner: String!, $name: String!, $number: Int!, $after: String!) {{
      repository(owner: $owner, name: $name) {{
        pullRequest(number: $number) {{ files(first: 100, after: $after) {{ {FILES} }} }}
      }}
    }}"""
    page = pull_request["files"]
    files = {}
    while True:
        files.update({f["path"]: f["additions"] + f["deletions"] for f in page["nodes"]})
        if not page["pageInfo"]["hasNextPage"]:
            return files
        page = graphql(
            query,
            owner=owner,
            name=name,
            number=pull_request["number"],
            after=page["pageInfo"]["endCursor"],
        )["repository"]["pullRequest"]["files"]


def create_missing_labels(repo):
    names = gh("--paginate", "--jq", ".[].name", f"repos/{repo}/labels?per_page=100")
    existing = names.lower().splitlines()
    for name, (color, description) in LABELS.items():
        if name.lower() not in existing:
            fields = {"name": name, "color": color, "description": description}
            args = [arg for key, value in fields.items() for arg in ("-f", f"{key}={value}")]
            gh(f"repos/{repo}/labels", *args)


def update_labels(repo, number, dry_run):
    pull_request = fetch_pull_request(repo, number)
    current = {label["name"] for label in pull_request["labels"]["nodes"]}
    events = [
        # A deleted account has no actor.
        (event["label"]["name"], (event["actor"] or {}).get("login"))
        for event in pull_request["timelineItems"]["nodes"]
    ]
    wanted = labels_for(pull_request["title"], changed_files(repo, pull_request))
    add, remove = plan_changes(wanted, current, labels_set_by_hand(events))
    report = {"number": number, "add": sorted(add), "remove": sorted(remove)}
    if dry_run:
        print(json.dumps({**report, "title": pull_request["title"]}), flush=True)
        return
    # Without the title: anyone can write one, and GitHub runs '##[...]' commands found in a log.
    print(json.dumps(report), flush=True)
    if add:
        args = [f"-flabels[]={label}" for label in sorted(add)]
        gh(f"repos/{repo}/issues/{number}/labels", *args)
    for label in sorted(remove):
        gh("-X", "DELETE", f"repos/{repo}/issues/{number}/labels/{quote(label, safe='')}")
    if add or remove:
        # GitHub asks for at least a second between writes.
        time.sleep(1)


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--repo", required=True, metavar="OWNER/NAME")
    parser.add_argument("--dry-run", action="store_true", help="print the changes, make none")
    parser.add_argument("--since", metavar="YYYY-MM-DD")
    parser.add_argument("numbers", nargs="*", type=int, metavar="PR_NUMBER")
    args = parser.parse_args()
    if bool(args.since) == bool(args.numbers):
        parser.error("give either PR numbers or --since")

    if not args.dry_run:
        create_missing_labels(args.repo)
    for number in args.numbers:
        update_labels(args.repo, number, args.dry_run)
    if args.since:
        for terms in ("is:open", f"is:merged merged:>={args.since}"):
            for number in search_pull_requests(args.repo, terms):
                update_labels(args.repo, number, args.dry_run)


if __name__ == "__main__":
    main()
