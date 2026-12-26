"""Static package/JSON UI contract tests; these do not emulate Bedrock's renderer."""
import hashlib
import importlib.util
import json
from pathlib import Path
import re
import struct
import unittest
import zipfile
import zlib

ROOT=Path(__file__).resolve().parents[1]
spec=importlib.util.spec_from_file_location('pack_builder',ROOT/'scripts/build-bedrock-pack.py')
builder=importlib.util.module_from_spec(spec)
spec.loader.exec_module(builder)

class BedrockPackTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.path=builder.build()
        with zipfile.ZipFile(cls.path) as archive:
            cls.files={n:archive.read(n) for n in archive.namelist()}
        cls.ui=json.loads(cls.files['ui/mona_spellforge.json'])

    def test_deterministic_resources_only_package(self):
        before=hashlib.sha256(self.path.read_bytes()).hexdigest()
        self.assertEqual(before,hashlib.sha256(builder.build().read_bytes()).hexdigest())
        for name in self.files:
            self.assertFalse(name.startswith(('/', '../')))
            self.assertNotIn('/../',name)
            self.assertFalse(any(name.startswith(prefix) for prefix in ['scripts/','sounds/','entities/','functions/']))
        manifest=json.loads(self.files['manifest.json'])
        self.assertEqual(['resources'],[m['type'] for m in manifest['modules']])
        self.assertEqual(builder.VERSION,manifest['header']['version'])
        self.assertEqual('684f2ff4-b2c5-5b91-b317-2e0076d0672d',manifest['header']['uuid'])

    def test_registration_preserves_existing_server_form_file(self):
        self.assertNotIn('ui/server_form.json',self.files)
        defs=json.loads(self.files['ui/_ui_defs.json'])['ui_defs']
        for name in defs:self.assertIn(name,self.files)
        router=json.loads(self.files['ui/mona_spellforge_router.json'])
        factory=router['main_screen_content']['controls'][0]['server_form_factory']
        self.assertEqual('factory',factory['type'])
        self.assertEqual({'long_form':'@mona_spellforge.long_router','custom_form':'@mona_spellforge.custom_router'},factory['control_ids'])
        # Registration contains only our files; the existing Splatoon UI remains independent.
        self.assertEqual(3,len(defs))

    def test_title_routing_matches_server_and_has_complementary_fallback(self):
        java=(ROOT/'paper/src/main/java/net/monacraft/spellforge/paper/BedrockUiProtocol.java').read_text(encoding='utf-8')
        prefix=re.search(r'PREFIX = "([^"]+)"',java).group(1)
        board=re.search(r'WORKBENCH = "([^"]+)"',java).group(1)
        regular=f"((#title_text - '{prefix}') = #title_text)"
        canvas=f"((#title_text - '{board}') = #title_text)"
        self.assertEqual('('+regular+' and '+canvas+')',self.ui['long_router']['controls'][0]['vanilla@server_form.long_form']['bindings'][1]['source_property_name'])
        self.assertEqual('(not '+canvas+')',self.ui['long_router']['controls'][2]['circuit@mona_spellforge.window']['bindings'][1]['source_property_name'])
        self.assertEqual(regular,self.ui['custom_router']['controls'][0]['vanilla@server_form.custom_form']['bindings'][1]['source_property_name'])
        for title in ['メニュー','Splatoon ロビー',prefix+'装備',board+'回路']:
            active=[prefix not in title and board not in title,prefix in title,board in title]
            self.assertEqual(1,sum(active))

    def test_reuses_native_input_and_response_controls(self):
        text=self.files['ui/mona_spellforge.json'].decode('utf-8')
        self.assertIn('native_content@$msf_body',text)
        self.assertNotIn('button.form_button_click',text) # Native collection index handling is untouched.
        self.assertNotIn('button.submit_custom_form',text)
        self.assertNotIn('button_mappings',text)
        self.assertEqual('button.menu_exit',self.ui['window']['controls'][4]['close@common_buttons.light_text_button']['$pressed_button_name'])

    def test_original_images_and_nineslice_are_complete(self):
        for name,data in self.files.items():
            if not name.endswith('.png'):continue
            self.assertTrue(data.startswith(b'\x89PNG\r\n\x1a\n'))
            pos=8;compressed=b'';width=height=0
            while pos<len(data):
                size=struct.unpack('>I',data[pos:pos+4])[0];kind=data[pos+4:pos+8];body=data[pos+8:pos+8+size]
                self.assertEqual(zlib.crc32(kind+body)&0xffffffff,struct.unpack('>I',data[pos+8+size:pos+12+size])[0])
                if kind==b'IHDR':width,height=struct.unpack('>II',body[:8])
                if kind==b'IDAT':compressed+=body
                pos+=size+12
            self.assertEqual(height*(1+width*4),len(zlib.decompress(compressed)))
        for name in ['window','header','button','button_focus','button_pressed']:
            data=json.loads(self.files[f'textures/monaspellforge/{name}.json'])
            self.assertEqual({'nineslice_size':2,'base_size':[16,16]},data)
        textures=re.findall(r'"(textures/monaspellforge/[^"\s]+)"',self.files['ui/mona_spellforge.json'].decode('utf-8'))
        for texture in textures:self.assertIn(texture+'.png',self.files)

    def test_responsive_window_geometry(self):
        window=self.ui['window']
        self.assertEqual(['100% - 16px','100% - 24px'],window['size'])
        self.assertEqual([420,300],window['max_size'])
        for sw,sh in [(256,144),(320,180),(480,270),(640,360),(1280,720),(180,320)]:
            width,height=min(sw-16,420),min(sh-24,300)
            self.assertLess(width,sw);self.assertLess(height,sh)
            self.assertGreater(height-62,32)
            self.assertGreater(width-78,80)
            self.assertLessEqual(40+height-62,height-19) # Body ends above the footer.

    def test_workbench_cell_actions_and_focus_are_unique(self):
        graph=json.loads(self.files['ui/mona_spellforge_workbench.json'])
        board=graph['node_board']['controls']
        cells=[value for item in board for key,value in item.items() if key.startswith('cell_')]
        self.assertEqual(25,len(cells))
        indexes=[];focus=set()
        for cell in cells:
            click=cell['controls'][1]['choose@common_buttons.light_text_button']
            indexes.append(click['collection_index']);focus.add(click['$focus_id'])
            self.assertEqual('button.form_button_click',click['$pressed_button_name'])
        self.assertEqual(list(range(25)),indexes)
        tools=graph['editor_tools']['controls']
        for item in tools:
            click=next(iter(item.values()));indexes.append(click['collection_index']);focus.add(click['$focus_id'])
        self.assertEqual(list(range(25))+list(range(27,39)),indexes)
        self.assertEqual(37,len(focus))
        for item in cells:
            c=item['controls'][1]['choose@common_buttons.light_text_button']
            for key in ['$focus_override_left','$focus_override_right','$focus_override_up','$focus_override_down']:
                self.assertIn(c[key],focus)
        self.assertEqual(25,board[0]['wire_state']['collection_index'])
        self.assertEqual(26,graph['node_inspector']['collection_index'])
        self.assertEqual([640,430],self.ui['long_router']['controls'][2]['circuit@mona_spellforge.window']['max_size'])

    def test_wire_vocabulary_and_assets_are_bounded(self):
        graph=json.loads(self.files['ui/mona_spellforge_workbench.json'])
        lines={k:v for item in graph['node_board']['controls'] for k,v in item.items() if re.fullmatch(r'[IO][0-9]+_[012]|H[0-4]_[0-5]_[012]|V[0-5]_[0-9]_[012]',k)}
        self.assertEqual(420,len(lines))
        for token,control in lines.items():
            self.assertIn('|'+token+'|',control['bindings'][0]['source_property_name'])
            self.assertEqual('wire_state',control['bindings'][0]['source_control_name'])
            self.assertIn(control['texture']+'.png',self.files)
        for category in ['empty','trigger','element','shape','target','modifier','logic']:
            for suffix in ['', '_selected']:
                self.assertIn('textures/monaspellforge/node_'+category+suffix+'.png',self.files)

if __name__=='__main__':unittest.main()
