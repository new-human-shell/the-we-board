"""Preserve both targets' requested App Group for a subsequent personal-team signer."""
import plistlib
import subprocess
import sys
import tempfile
from pathlib import Path


def run(*args):
    return subprocess.run(args, check=True, stdout=subprocess.PIPE).stdout


def check_targets(host, keyboard):
    # These two targets ship together in both the personal and family IPA.
    for key in ("CFBundleVersion", "CFBundleShortVersionString", "MinimumOSVersion", "UIDeviceFamily"):
        if not host.get(key) or keyboard.get(key) != host[key]:
            raise ValueError(f"App and keyboard disagree on {key}")
    group = host["WeBoardGroup"]
    if (group != "group." + host["CFBundleIdentifier"]
            or keyboard["WeBoardGroup"] != group
            or keyboard["CFBundleIdentifier"] != host["CFBundleIdentifier"] + ".keyboard"
            or keyboard["NSExtension"]["NSExtensionPointIdentifier"] != "com.apple.keyboard-service"):
        raise ValueError("App and keyboard must have matching identifiers and a shared App Group")
    return group


def package(source, output):
    with tempfile.TemporaryDirectory() as temp:
        root = Path(temp)
        run("ditto", "-x", "-k", source, root)
        payload = root / "Payload"
        app = payload / "WeBoard.app"
        keyboard = app / "PlugIns/WeBoardKeyboard.appex"
        host_info = plistlib.loads((app / "Info.plist").read_bytes())
        extension_info = plistlib.loads((keyboard / "Info.plist").read_bytes())
        group = check_targets(host_info, extension_info)

        template = Path(__file__).with_name("WeBoard.entitlements").read_bytes()
        entitlements = plistlib.loads(template.replace(b"$(WEBOARD_GROUP)", group.encode()))
        if entitlements["com.apple.security.application-groups"] != [group]:
            raise ValueError("App Group missing from signing entitlements")
        entitlement_file = root / "personal.plist"
        entitlement_file.write_bytes(plistlib.dumps(entitlements))

        # Seal nested code first. Never attach the app's entitlements to a library.
        nested = [path for path in app.rglob("*") if path.suffix in (".dylib", ".framework")]
        for path in sorted(nested, key=lambda p: len(p.parts), reverse=True):
            run("codesign", "--force", "--sign", "-", "--timestamp=none", path)
        for bundle, info in ((keyboard, extension_info), (app, host_info)):
            binary = bundle / info["CFBundleExecutable"]
            run("xcrun", "lipo", binary, "-verify_arch", "arm64")
            platform = run("xcrun", "vtool", "-arch", "arm64", "-show-build", binary).splitlines()
            if not any(line.split() == [b"platform", b"IOS"] for line in platform):
                raise ValueError(f"Expected an iPhone device executable in {bundle.name}")
            run("codesign", "--force", "--sign", "-", "--timestamp=none", "--generate-entitlement-der",
                "--entitlements", entitlement_file, bundle)
            signed = run("codesign", "--display", "--entitlements", ":-", binary)
            if plistlib.loads(signed) != entitlements:
                raise ValueError(f"Missing personal-signing entitlements in {bundle.name}")

        run("codesign", "--verify", "--deep", "--strict", app)
        run("ditto", "-c", "-k", "--norsrc", "--keepParent", payload, output)


if __name__ == "__main__":
    package(Path(sys.argv[1]).resolve(), Path(sys.argv[2]).resolve())
