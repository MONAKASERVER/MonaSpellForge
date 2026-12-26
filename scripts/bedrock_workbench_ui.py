"""Original JSON UI graph canvas; native collection indexes remain authoritative."""

CELLS=25
WIRE_INDEX=25
INSPECTOR_INDEX=26
FIRST_ACTION=27
ACTION_COUNT=12

def collection(index,target,source='#form_button_text'):
    return {'binding_name':source,'binding_name_override':target,'binding_type':'collection','binding_collection_name':'form_buttons'}

def button(index,focus,small=False):
    return {
        'collection_index':index,'collection_name':'form_buttons',
        '$pressed_button_name':'button.form_button_click',
        '$button_text':'#form_button_text','$button_text_binding_type':'collection',
        '$button_text_grid_collection_name':'form_buttons',
        '$button_font_scale_factor':0.7 if small else 0.8,
        '$button_text_max_size':['100% - 3px',24],
        '$focus_id':focus,
        'bindings':[{'binding_type':'collection_details','binding_collection_name':'form_buttons'}],
    }

def line(token,x,y,width,height,color):
    return {'type':'image','texture':f'textures/monaspellforge/wire_{color}',
        'size':[width,height],'anchor_from':'top_left','anchor_to':'top_left','offset':[x,y],
        'layer':1,'visible':False,
        'bindings':[{'binding_type':'view','source_control_name':'wire_state','resolve_sibling_scope':True,
            'source_property_name':f"(not ((#text - '|{token}|') = #text))",'target_property_name':'#visible'}]}

def definition():
    data={'namespace':'mona_spellforge',
        'workbench_scroll@common.scrolling_panel':{
            'size':['100%','100%'],'$show_background':False,
            '$scrolling_content':'mona_spellforge.workbench_content',
            '$scroll_size':[5,'100% - 4px'],'$scrolling_pane_size':['100% - 6px','100% - 2px'],
            '$scrolling_pane_offset':[0,0],'$scroll_bar_right_padding_size':[0,0]},
        'workbench_content':{'type':'stack_panel','orientation':'vertical','size':['100%','100%c'],
            'anchor_from':'top_left','anchor_to':'top_left','controls':[
                {'status':{'type':'label','size':['100%','default'],'text':'#form_text',
                    'color':[0.8,0.92,0.96],'font_scale_factor':0.85,'shadow':False}},
                {'padding':{'type':'panel','size':['100%',6]}},
                {'board@mona_spellforge.node_board':{}},
                {'tools@mona_spellforge.editor_tools':{}},
                {'inspector@mona_spellforge.node_inspector':{}}
            ]}}
    controls=[{'wire_state':{'type':'label','text':'#text','size':[0,0],'alpha':0,
        'collection_index':WIRE_INDEX,'collection_name':'form_buttons',
        'bindings':[collection(WIRE_INDEX,'#text')]}}]
    # Route through gaps between nodes; cells cover no channel. Selection is cyan.
    levels=[42*(i//2)+(18 if i%2 else 0) for i in range(11)]
    for color in range(3):
        for x in range(5):
            for row in range(6):
                token=f'H{x}_{row}_{color}'
                controls.append({token:line(token,f'{20*x}%',42*row,'20%',2,color)})
        for x in range(6):
            for y in range(10):
                token=f'V{x}_{y}_{color}'
                controls.append({token:line(token,f'{20*x}%',levels[y],2,levels[y+1]-levels[y],color)})
        for slot in range(25):
            row,col=divmod(slot,5)
            for kind,offset in [('I',0),('O',18)]:
                token=f'{kind}{slot}_{color}'
                controls.append({token:line(token,f'{col*20+offset}%',row*42+18,'2%',2,color)})
    for slot in range(CELLS):
        row,col=divmod(slot,5)
        focus=f'msf_cell_{slot}'
        click=button(slot,focus,True)
        click.update({'size':['100%','100%'],'layer':4,'$default_button_texture':'textures/monaspellforge/clear',
            '$focus_override_left':f'msf_cell_{row*5+(col-1)%5}',
            '$focus_override_right':f'msf_cell_{row*5+(col+1)%5}',
            '$focus_override_up':f'msf_cell_{((row-1)%5)*5+col}',
            '$focus_override_down':f'msf_cell_{(row+1)*5+col}' if row<4 else f'msf_action_{col}'})
        controls.append({f'cell_{slot}':{
            'type':'panel','size':['16%',32], 'offset':[f'{col*20+2}%',row*42+2],
            'anchor_from':'top_left','anchor_to':'top_left','layer':3,
            'controls':[
                {'tile':{'type':'image','texture':'#texture','size':['100%','100%'],
                    'collection_index':slot,'collection_name':'form_buttons','layer':1,
                    'bindings':[collection(slot,'#texture','#form_button_texture'),collection(slot,'#texture_file_system','#form_button_texture_file_system')]}},
                {'choose@common_buttons.light_text_button':click}
            ]}})
    data['node_board']={'type':'panel','size':['100% - 4px',212],
        'anchor_from':'top_left','anchor_to':'top_left','controls':controls}
    tools=[]
    for i in range(ACTION_COUNT):
        row,col=divmod(i,4)
        item=button(FIRST_ACTION+i,f'msf_action_{i}',True)
        item.update({'size':['24%',28],'offset':[f'{25*col}%',row*30],
            'anchor_from':'top_left','anchor_to':'top_left',
            '$focus_override_left':f'msf_action_{row*4+(col-1)%4}',
            '$focus_override_right':f'msf_action_{row*4+(col+1)%4}',
            '$focus_override_up':f'msf_action_{i-4}' if row else f'msf_cell_{20+col}',
            '$focus_override_down':f'msf_action_{(i+4)%ACTION_COUNT}'})
        tools.append({f'action_{i}@common_buttons.light_text_button':item})
    data['editor_tools']={'type':'panel','size':['100%',94],'controls':tools}
    data['node_inspector']={'type':'label','text':'#text','size':['100% - 4px','default'],
        'color':[0.84,0.94,0.98],'shadow':False,'font_scale_factor':0.9,
        'collection_index':INSPECTOR_INDEX,'collection_name':'form_buttons',
        'bindings':[collection(INSPECTOR_INDEX,'#text')]}
    return data
