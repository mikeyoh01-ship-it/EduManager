"""Private adapter for the authenticated server. No client-provided file paths."""
import json
from pathlib import Path
import sys
from types import SimpleNamespace

sys.path.insert(0, str(Path(__file__).resolve().parent))
from review_batch import run, unique_keys


def main():
    root = Path(sys.argv[1])
    if not root.is_absolute() or any((root / name).is_symlink() for name in (
            "education.xlsx", "payments.zip", "inventory.json", "masters.json", "history", "after.json")):
        raise ValueError("invalid staging path")
    request = sys.stdin.buffer.read(65537)
    if len(request) > 65536:
        raise ValueError("request too large")
    event = json.loads(request, object_pairs_hook=unique_keys) if request else None
    after = root / "after.json"
    args = SimpleNamespace(education=root / "education.xlsx", payments=root / "payments.zip",
                           manifest=root / "inventory.json", masters=root / "masters.json",
                           history=root / "history", record=None, event=event, admin=True,
                           after=after if after.exists() else None)
    report, _ = run(args)
    return report


if __name__ == "__main__":
    try:
        result = main()
    except Exception:
        result = {"error": "INVALID_REQUEST"}
    print(json.dumps(result, separators=(",", ":")))
