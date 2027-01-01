"""Plan Nova's next release without changing the branch's version fields."""
import argparse
import pathlib
import re
import subprocess
import xml.etree.ElementTree as ET

TAG = re.compile(r"v([1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,2})")
NS = "{http://schemas.android.com/apk/res/android}"
PACKAGE = "com.dsh.novaproxy"


def parse(tag):
    match = TAG.fullmatch(tag)
    if not match:
        raise ValueError(f"Invalid release tag: {tag}")
    return tuple(map(int, match.groups()))


def code(version):
    major, minor, patch = version
    return major * 1000000 + minor * 1000 + patch


def next_tag(tags, requested="", previous=""):
    stable = [parse(tag) for tag in tags if TAG.fullmatch(tag)]
    if previous:
        stable.append(parse(previous))
    if not stable:
        raise ValueError("No previous stable version; specify/check baseline first")
    highest = max(stable)
    if requested:
        version = parse(requested)
        if version <= highest:
            raise ValueError("Release tag must be newer than all existing stable tags")
    else:
        major, minor, patch = highest
        value = code(highest) + 1
        version = (value // 1000000, value // 1000 % 1000, value % 1000)
        if version[0] > 999:
            raise ValueError("Version range exhausted")
    return "v%d.%d.%d" % version


def apk_version(badging):
    match = re.search(r"^package: name='([^']+)' versionCode='([0-9]+)' versionName='([^']+)'", badging, re.M)
    if not match or match[1] != PACKAGE:
        raise ValueError("Unexpected APK package or invalid badging")
    return int(match[2]), match[3]


def set_manifest(path, tag):
    version = parse(tag)
    text = path.read_text()
    if ET.fromstring(text).get("package") != PACKAGE:
        raise ValueError("Unexpected manifest package")
    for field, value in (("versionName", tag[1:]), ("versionCode", code(version))):
        text, count = re.subn(f'android:{field}="[^"]+"', f'android:{field}="{value}"', text)
        if count != 1:
            raise ValueError(f"Invalid manifest field {field}")
    path.write_text(text)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("mode", choices=["plan", "apply", "verify"])
    parser.add_argument("--tag", default="")
    parser.add_argument("--previous", default="")
    parser.add_argument("--badging", type=pathlib.Path)
    parser.add_argument("--manifest", type=pathlib.Path, default=pathlib.Path("AndroidManifest.xml"))
    args = parser.parse_args()
    if args.mode == "plan":
        tags = subprocess.check_output(["git", "tag", "--list"], text=True).splitlines()
        tag = next_tag(tags, args.tag, args.previous)
        print(tag)
    elif args.mode == "apply":
        set_manifest(args.manifest, args.tag)
    else:
        expected = code(parse(args.tag))
        actual, name = apk_version(args.badging.read_text())
        if (actual, name) != (expected, args.tag[1:]):
            raise ValueError("APK version does not match tag")
        if args.previous and expected <= code(parse(args.previous)):
            raise ValueError("APK version is not newer than previous release")


if __name__ == "__main__":
    main()
