from pathlib import Path
import hashlib,time
import json,re
ROOT=Path(__file__).resolve().parents[1]
root=ROOT/'fabric/run/workspace-preview'
values=json.loads((root/'updater-result.json').read_text(encoding='utf-8'))
game=Path(values['gameDirectory'])
plan=game/'config/monaspellforge-updater/pending.properties'
for _ in range(120):
 text=plan.read_text()
 if 'state=installed' in text:break
 time.sleep(.25)
else:raise RuntimeError('Installer did not complete: '+(game/'config/monaspellforge-updater/installer.log').read_text(errors='replace'))
installed=game/'mods/MonaSpellForge-initial.jar'
sha=lambda p:hashlib.sha256(p.read_bytes()).hexdigest()
assert sha(installed)!=values['oldSha256'],'old JAR still installed'
version=re.search(r'version = "([^"]+)"',(ROOT/'build.gradle.kts').read_text()).group(1)
assert sha(installed)==sha(ROOT/'fabric/build/libs'/f'MonaSpellForge-Fabric-26.1.2-{version}.jar')
backups=list((game/'config/monaspellforge-updater/backups').glob('*.bak'))
assert any(sha(p)==values['oldSha256'] for p in backups),'original backup missing'
assert len(list((game/'mods').glob('*.jar')))==1,'duplicate loadable JAR'
print('UPDATER_PREVIEW_COMPLETE: actual Minecraft exit, helper application, original backup and single installed JAR verified; mode='+values['mode'])
