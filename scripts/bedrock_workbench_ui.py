"""Original JSON UI graph canvas; native collection indexes remain authoritative."""

CELLS=25
WIRE_INDEX=25
INSPECTOR_INDEX=26
FIRST_ACTION=27
ACTION_COUNT=12

def collection(target,source='#form_button_text'):
    return {'binding_name':source,'binding_name_override':target,'binding_type':'collection','binding_collection_name':'form_buttons'}

def button(focus,small=False):
    return {
        '$pressed_button_name':'button.form_button_click',
        '$button_text':'#form_button_text','$button_text_binding_type':'collection',
        '$button_text_grid_collection_name':'form_buttons',
        '$button_font_scale_factor':0.65 if small else 0.8,
        '$button_text_max_size':['100% - 3px','100% - 2px'],
        '$focus_id':focus,
        'bindings':[{'binding_type':'collection_details','binding_collection_name':'form_buttons'}],
    }

def line(token,x,y,width,height,color):
    return {'type':'image','texture':f'textures/monaspellforge/wire_{color}',
        'size':[width,height],'anchor_from':'top_left','anchor_to':'top_left','offset':[x,y],
        'layer':1,'visible':False,
        'bindings':[{'binding_type':'view','source_control_name':'wire_state','resolve_sibling_scope':False,
            'source_property_name':f"(not ((#text - '|{token}|') = #text))",'target_property_name':'#visible'}]}

def definition():
    data={'namespace':'mona_spellforge',
        # Keep the entire board and tools in a bounded viewport. No tall scrolling stack.
        'workbench_scroll':{
            'type':'panel','size':['100%','100%'],
            'anchor_from':'top_left','anchor_to':'top_left',
            'controls':[
                {'status':{'type':'label','size':['100%',14],'text':'#form_text',
                    'anchor_from':'top_left','anchor_to':'top_left',
                    'color':[0.8,0.92,0.96],'font_scale_factor':0.65,'shadow':False}},
                {'board@mona_spellforge.node_board':{'offset':[0,16]}},
                {'tools@mona_spellforge.editor_tools':{}},
            ]}}
    controls=[{'wire_source':{'type':'panel','size':[0,0],
        'collection_index':WIRE_INDEX,
        'controls':[{'wire_state':{'type':'label','text':'#text','size':[0,0],'alpha':0,
            'bindings':[collection('#text')]}}]}}]
    # Route through gaps between nodes; cells cover no channel. Selection is cyan.
    levels=[20*(i//2)+(9 if i%2 else 0) for i in range(11)]
    for color in range(3):
        for x in range(5):
            for row in range(6):
                token=f'H{x}_{row}_{color}'
                controls.append({token:line(token,f'{20*x}%',f'{20*row}%','20%',1,color)})
        for x in range(6):
            for y in range(10):
                token=f'V{x}_{y}_{color}'
                controls.append({token:line(token,f'{20*x}%',f'{levels[y]}%',1,f'{levels[y+1]-levels[y]}%',color)})
        for slot in range(25):
            row,col=divmod(slot,5)
            for kind,offset in [('I',0),('O',18)]:
                token=f'{kind}{slot}_{color}'
                controls.append({token:line(token,f'{col*20+offset}%',f'{row*20+9}%','2%',1,color)})
    for slot in range(CELLS):
        row,col=divmod(slot,5)
        focus=f'msf_cell_{slot}'
        click=button(focus,True)
        click.update({'size':['100%','100%'],'layer':4,'$default_button_texture':'textures/monaspellforge/clear',
            '$focus_override_left':f'msf_cell_{row*5+(col-1)%5}',
            '$focus_override_right':f'msf_cell_{row*5+(col+1)%5}',
            '$focus_override_up':f'msf_cell_{((row-1)%5)*5+col}',
            '$focus_override_down':f'msf_cell_{(row+1)*5+col}' if row<4 else f'msf_action_{col}'})
        controls.append({f'cell_{slot}':{
            'type':'panel','collection_index':slot,
            'size':['20% - 4px','20% - 3px'], 'offset':[f'{col*20}% + 2px',f'{row*20}% + 1px'],
            'anchor_from':'top_left','anchor_to':'top_left','layer':3,
            'controls':[
                {'tile':{'type':'image','texture':'#texture','keep_ratio':False,'size':['100%','100%'],
                    'layer':1,
                    'bindings':[collection('#texture','#form_button_texture'),collection('#texture_file_system','#form_button_texture_file_system')]}},
                {'choose@common_buttons.light_text_button':click}
            ]}})
    data['node_board']={'type':'panel','collection_name':'form_buttons','size':['100%','100% - 66px'],
        'anchor_from':'top_left','anchor_to':'top_left','controls':controls}
    tools=[]
    for i in range(ACTION_COUNT):
        row,col=divmod(i,6)
        item=button(f'msf_action_{i}',True)
        item.update({'size':['100%','100%'],
            'anchor_from':'top_left','anchor_to':'top_left',
            '$focus_override_left':f'msf_action_{row*6+(col-1)%6}',
            '$focus_override_right':f'msf_action_{row*6+(col+1)%6}',
            '$focus_override_up':f'msf_action_{i-6}' if row else f'msf_cell_{20+min(col,4)}',
            '$focus_override_down':f'msf_action_{i+6}' if not row else f'msf_cell_{min(col,4)}'})
        tools.append({f'action_slot_{i}':{
            'type':'panel','collection_index':FIRST_ACTION+i,
            'size':['16.666% - 2px',22],'offset':[f'{col*100/6:.4f}%',row*24],
            'anchor_from':'top_left','anchor_to':'top_left',
            'controls':[{f'action_{i}@common_buttons.light_text_button':item}]}})
    data['editor_tools']={'type':'panel','collection_name':'form_buttons','size':['100%',46],
        'anchor_from':'bottom_left','anchor_to':'bottom_left','controls':tools}
    return data
