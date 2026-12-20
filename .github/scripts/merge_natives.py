import sys
import zipfile
from pathlib import Path

PLATFORMS = ["linux-x86_64", "linux-aarch64", "windows-x86_64", "macos-x86_64", "macos-aarch64"]


def runtime_jar(directory: Path) -> Path:
    matches = [p for p in directory.glob("ferrum-*.jar") if not p.name.endswith("-sources.jar")]
    if not matches:
        raise SystemExit(f"no runtime jar found in {directory}")
    return matches[0]


def main() -> None:
    if len(sys.argv) != 3:
        raise SystemExit("usage: merge_natives.py <artifacts-dir> <output-jar>")

    artifacts = Path(sys.argv[1])
    output = Path(sys.argv[2])
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_bytes(runtime_jar(artifacts / "ferrum-linux-x86_64").read_bytes())

    with zipfile.ZipFile(output, "a") as target:
        existing = set(target.namelist())
        for platform in PLATFORMS:
            source_path = runtime_jar(artifacts / f"ferrum-{platform}")
            with zipfile.ZipFile(source_path) as source:
                for entry in source.namelist():
                    prefix = f"native/{platform}/"
                    if entry.startswith(prefix) and not entry.endswith("/") and entry not in existing:
                        target.writestr(entry, source.read(entry))
                        existing.add(entry)

    with zipfile.ZipFile(output) as merged:
        names = set(merged.namelist())
    missing = [p for p in PLATFORMS if not any(n.startswith(f"native/{p}/") for n in names)]
    if missing:
        raise SystemExit(f"missing native libraries: {missing}")
    print("Bundled platforms:", ", ".join(PLATFORMS))


if __name__ == "__main__":
    main()
