"""Check packaged client artifacts, including loader isolation and embedded UI dependencies."""
import argparse
import hashlib
import io
import json
import re
from pathlib import Path
import tomllib
import zipfile


def verify(root: Path, version: str) -> None:
    for module, loader in [("fabric", "Fabric"), ("neoforge", "NeoForge"), ("forge", "Forge")]:
        path = root / module / "build/libs" / f"MonaSpellForge-{loader}-26.1.2-{version}.jar"
        with zipfile.ZipFile(path) as jar:
            names = set(jar.namelist())
            for name in [
                "net/monacraft/spellforge/fabric/SpellForgeScreen.class",
                "net/monacraft/spellforge/fabric/SaveBeforePlay.class",
                "net/monacraft/spellforge/fabric/RadialSpellScreen.class",
                "net/monacraft/spellforge/fabric/MagicEquipmentScreen.class",
                "net/monacraft/spellforge/fabric/BridgePayload.class",
                "net/monacraft/spellforge/fabric/mixin/GuiMovementInputMixin.class",
                "net/monacraft/spellforge/compiler/CircuitCompiler.class",
                "org/java_websocket/server/WebSocketServer.class",
                "assets/monaspellforge/desktop/desktop-helper.jar",
            ]:
                # Fabric uses Loader's supported jar-in-jar dependency mechanism.
                if module == "fabric" and (name.startswith("org/") or "/compiler/" in name):
                    assert any(name in zipfile.ZipFile(io.BytesIO(jar.read(n))).namelist() for n in names if n.startswith("META-INF/jars/") and n.endswith(".jar")), (path.name, name)
                else:
                    assert name in names, (path.name, name)
            assert "${version}" not in jar.read("fabric.mod.json" if module == "fabric" else
                "META-INF/neoforge.mods.toml" if module == "neoforge" else "META-INF/mods.toml").decode()
            if module == "fabric":
                metadata = json.loads(jar.read("fabric.mod.json"))
                assert metadata["version"] == version
                assert metadata["entrypoints"]["client"] == ["net.monacraft.spellforge.fabric.FabricEntrypoint"]
                assert "assets/monaspellforge/updater/updater-helper.jar" in names
            else:
                metadata = tomllib.loads(jar.read("META-INF/neoforge.mods.toml" if module == "neoforge" else "META-INF/mods.toml").decode())
                assert metadata["mods"][0]["version"] == version
                assert metadata["mods"][0]["modId"] == "monaspellforge"
                assert "fabric.mod.json" not in names
                assert "org/slf4j/Logger.class" not in names
                for name in names:
                    if name.endswith(".class"):
                        assert b"net/fabricmc/" not in jar.read(name), (path.name, name)
                assert "assets/monaspellforge/updater/updater-helper.jar" not in names
            pack = json.loads(jar.read("pack.mcmeta"))["pack"]
            assert pack["min_format"] == [84, 0] and pack["max_format"] == [84, 0]
            mixins = json.loads(jar.read("monaspellforge.client.mixins.json"))
            assert "GuiMovementInputMixin" in mixins["client"]
            assert mixins["compatibilityLevel"] == ("JAVA_21" if module == "forge" else "JAVA_25")
            injector = jar.read("net/monacraft/spellforge/fabric/mixin/GuiMovementInputMixin.class")
            assert int.from_bytes(injector[6:8], "big") == (65 if module == "forge" else 69)
            print(f"PASS {path.name} {hashlib.sha256(path.read_bytes()).hexdigest()}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("version", nargs="?")
    args = parser.parse_args()
    root = Path(__file__).resolve().parent.parent
    version = args.version or re.search(r'version\s*=\s*"([^"]+)"', (root / "build.gradle.kts").read_text(encoding="utf-8")).group(1)
    verify(root, version)
