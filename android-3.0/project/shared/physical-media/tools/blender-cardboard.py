"""build(output, nes_source_glb, n64_source_directory) in an isolated Blender MCP scene."""
import bpy, math, runpy
from pathlib import Path
from mathutils import Vector

helpers = runpy.run_path(str(Path(__file__).with_name('blender-retail.py')))
for name in ['clear', 'bco', 'empty', 'mat', 'mesh', 'rect', 'plate', 'block', 'band', 'mark', 'export']:
    globals()[name] = helpers[name]

def bevel(obj, width=.25, segments=3):
    bpy.context.view_layer.objects.active=obj
    mod=obj.modifiers.new('edge radii','BEVEL');mod.width=width*.001;mod.segments=segments
    mod=obj.modifiers.new('weighted normals','WEIGHTED_NORMAL')
    return obj

def printed(name, parent, points, material, uv=None):
    if uv is None:
        axes=sorted(range(3),key=lambda i:max(p[i] for p in points)-min(p[i] for p in points),reverse=True)[:2]
        lo=[min(p[i] for p in points) for i in axes];span=[max(p[i] for p in points)-lo[k] for k,i in enumerate(axes)]
        uv=[tuple((p[i]-lo[k])/max(span[k],.001) for k,i in enumerate(axes)) for p in points]
    return mesh(name,parent,points,[tuple(range(len(points)))],material,uv)

def label(parent, x,y,w,h,z,name='media_label',back=False,r=1.5):
    points=rect(x,y,w,h,r)
    material=mat(name,(.91,.9,.86),.6)
    vs=[(a,b,z) for a,b in points]
    uv=[((a-x)/w+.5,(b-y)/h+.5) for a,b in points]
    if back: vs.reverse();uv.reverse()
    return printed(name,parent,vs,material,uv)

def paper_material(name, color):
    import numpy as np
    m=mat(name,color,.84)
    rng=np.random.default_rng(64)
    noise=rng.normal(0,.012,(128,128,1))
    pixels=np.concatenate((np.clip(np.array(color)[None,None,:]+noise,0,1),np.ones((128,128,1))),axis=2).astype('float32')
    image=bpy.data.images.new(name+' fibers',128,128,alpha=True)
    image.pixels.foreach_set(pixels.ravel());image.pack()
    tex=m.node_tree.nodes.new('ShaderNodeTexImage');tex.image=image
    m.node_tree.links.new(tex.outputs['Color'],m.node_tree.nodes.get('Principled BSDF').inputs['Base Color'])
    return m

def panel(name,parent,vs,white,kraft,thickness=.45):
    o=printed(name,parent,vs,white)
    o.data.materials.append(kraft)
    mod=o.modifiers.new('paperboard thickness','SOLIDIFY');mod.thickness=thickness*.001;mod.offset=-1
    mod.material_offset=1;mod.material_offset_rim=1
    return o

def crease(parent,a,b,material):
    direction=Vector(b)-Vector(a)
    bpy.ops.mesh.primitive_cylinder_add(vertices=8,radius=.00014,depth=direction.length*.001)
    o=bpy.context.object;o.name='scored_fold';o.parent=parent;o.location=bco((Vector(a)+Vector(b))*.5)
    o.rotation_euler=Vector(bco(direction)).to_track_quat('Z','Y').to_euler();o.data.materials.append(material)

def carton_shell(key,w,h,d,opening_edge):
    clear()
    white=paper_material('coated_cardboard',(.91,.9,.86));kraft=paper_material('uncoated_cardboard',(.55,.5,.4))
    exterior=mat('black_carton_print',(.005,.005,.005),.84)
    if key == 'gba':
        exterior.name = 'gba_silver_print'
        image = bpy.data.images.load(str(Path(__file__).resolve().parents[1] / 'assets/models/gba-silver.png'))
        image.pack()
        texture = exterior.node_tree.nodes.new('ShaderNodeTexImage')
        texture.image = image
        exterior.node_tree.links.new(texture.outputs['Color'], exterior.node_tree.nodes.get('Principled BSDF').inputs['Base Color'])
    edge=mat('compressed_fold',(.64,.6,.51),.95)
    root=empty(key+'-carton');body=empty('case_body',root);rig=empty('carton_rig',body)
    portrait=opening_edge=='top'
    rw,rh=(h,w) if portrait else (w,h)
    if portrait:rig.rotation_euler.y=-math.pi/2
    root['dimensionsMm']={'width':w,'height':h,'depth':d}
    root['closedBounds']={'width':w*.001,'height':h*.001,'depth':d*.001}
    root['packaging']='cardboard';root['openingEdge']=opening_edge
    root['trayTravelM']=(h+8 if portrait else w+8)*.001
    root['mediaHomeM']=[0,0,-.001]
    root['artwork']={'front':'artwork_front','back':'artwork_back','spine':'artwork_spine'}
    # The front and back remain in the display's axes even on top-opening cartons.
    for side,z in [('front',d/2),('back',-d/2)]:
        vs=[(-w/2,-h/2,z),(w/2,-h/2,z),(w/2,h/2,z),(-w/2,h/2,z)]
        if side=='back':vs=[vs[1],vs[0],vs[3],vs[2]]
        panel('printed_'+side,body,vs,exterior,kraft)
        printed('artwork_'+side,body,[(x,y,zz+(.035 if side=='front' else -.035)) for x,y,zz in vs],exterior,[(0,0),(1,0),(1,1),(0,1)])
    # Two long walls and the opposite, sealed end, each with its own scored seam.
    for y,sign in [(-rh/2,-1),(rh/2,1)]:
        vs=[(-rw/2,y,-d/2),(rw/2,y,-d/2),(rw/2,y,d/2),(-rw/2,y,d/2)]
        if sign>0:vs.reverse()
        panel('long_wall',rig,vs,exterior,kraft)
        crease(rig,(-rw/2,y,d/2),(rw/2,y,d/2),exterior)
    panel('sealed_end',rig,[(-rw/2,-rh/2,-d/2),(-rw/2,-rh/2,d/2),(-rw/2,rh/2,d/2),(-rw/2,rh/2,-d/2)],exterior,kraft)
    panel('glued_seam',rig,[(-rw/2+.6,-rh/2+1,-d/2+.8),(-rw/2+9,-rh/2+1,-d/2+.8),(-rw/2+9,rh/2-1,-d/2+.8),(-rw/2+.6,rh/2-1,-d/2+.8)],kraft,kraft)
    # Shared artwork contracts address the upright left spine.
    printed('artwork_spine',body,[(-w/2-.04,-h/2,-d/2),(-w/2-.04,-h/2,d/2),(-w/2-.04,h/2,d/2),(-w/2-.04,h/2,-d/2)],exterior,[(0,0),(1,0),(1,1),(0,1)])
    flap=empty('carton_flap',rig,(rw/2,0,-d/2))
    panel('end_flap',flap,[(0,-rh/2+.3,0),(0,rh/2-.3,0),(0,rh/2-.3,d),(0,-rh/2+.3,d)],exterior,kraft)
    crease(flap,(0,-rh/2,0),(0,rh/2,0),exterior)
    tuck=empty('carton_tuck',flap,(0,0,d-.4))
    panel('rounded_tuck_tab',tuck,[(0,-rh/2+2,0),(0,rh/2-2,0),(-9,rh/2-2,0),(-13,rh/2-6,0),(-13,-rh/2+6,0),(-9,-rh/2+2,0)],kraft,kraft)
    for sign in [-1,1]:
        dust=empty('dust_'+('lower' if sign<0 else 'upper'),rig,(rw/2-.55,sign*(rh/2-.4),0))
        points=[(0,0,-d/2+.5),(0,0,d/2-.6),(0,-sign*16,d/2-2),(0,-sign*20,d/2-6),(0,-sign*20,-d/2+4)]
        if sign>0:points.reverse()
        panel('dust_flap',dust,points,white,kraft)
        crease(dust,(0,0,-d/2+1),(0,0,d/2-1),edge)
    tray=empty('cardboard_tray',body)
    return root,tray,white,kraft,edge

def carton(out,key,w,h,d,cart):
    root,tray,white,kraft,edge=carton_shell(key,w,h,d,'top' if key=='nes' else 'right')
    tw,th=w-3,h-3
    cw,ch=cart[0]+2.4,cart[1]+2.4
    z0=-d/2+1.2;zt=d/2-1.9;floor=-cart[2]/2-1
    hole=rect(0,0,21,13,6)
    plate('tray_base_with_finger_hole',tray,rect(0,0,tw,th,.8),z0,.5,kraft,[] if key=='n64' else [hole])
    if key=='n64':
        bridge=[(-29,-ch/2),(29,-ch/2),(18,-ch/2+18),(16,0),(19,ch/2-17),(29,ch/2),(-29,ch/2),(-19,ch/2-17),(-16,0),(-18,-ch/2+18)]
        plate('tray_folded_centre_bridge',tray,bridge,z0+.5,.45,white)
        opening=[(-cw/2,-ch/2),(cw/2,-ch/2),(cw/2,ch/2-11),(cw/2-10,ch/2-4),(cw/2-24,ch/2),(24-cw/2,ch/2),(10-cw/2,ch/2-4),(-cw/2,ch/2-11)]
        plate('die_cut_n64_support',tray,rect(0,0,tw,th,.8),zt,.48,white,[opening])
    else:
        opening=rect(0,0,cw,ch,1.4)
    # Folded beams have sloping shoulders, hollow sides, locking feet and mitred corners.
    for axis in [0,1]:
        outer=(tw if axis==0 else th)/2
        inner=(cw if axis==0 else ch)/2
        along=(th if axis==0 else tw)/2
        for sign in [-1,1]:
            def p(u,v,z):return (sign*u,v,z) if axis==0 else (v,sign*u,z)
            topinner=inner+(.8 if key=='n64' else 1.8)
            segments=[[(outer,-along,z0),(outer,along,z0),(outer,along,zt),(outer,-along,zt)],
                      [(outer,-along,zt),(outer,along,zt),(topinner,along-(outer-topinner),zt-.5),(topinner,-along+(outer-topinner),zt-.5)],
                      [(topinner,-along+(outer-topinner),zt-.5),(topinner,along-(outer-topinner),zt-.5),(inner,along-(outer-inner),floor),(inner,-along+(outer-inner),floor)],
                      [(inner,-along+(outer-inner),floor),(inner,along-(outer-inner),floor),(max(0,inner-8),along-(outer-inner)-3,floor-.2),(max(0,inner-8),-along+(outer-inner)+3,floor-.2)]]
            for i,pts in enumerate(segments):
                vertices=[p(*v) for v in pts]
                if (axis==0 and sign<0) or (axis==1 and sign>0):vertices.reverse()
                panel('tray_fold_'+str(axis)+'_'+str(sign)+'_'+str(i),tray,vertices,white,kraft,.48)
            crease(tray,p(topinner,-along+(outer-topinner),zt-.5),p(topinner,along-(outer-topinner),zt-.5),edge)
    # The booklet rests behind the insert, not inside an imaginary hinged lid.
    empty('case_lid',tray,(0,0,z0+.8))
    root['booklet']={'center':[0,0,0],'size':[(w-13)*.001,(h-13)*.001],'thickness':.0012,'cover':1}
    export(out,key+'-carton')

def contacts(root,width,y,z,n):
    pcb=mat('phenolic_pcb',(.12,.23,.085),.65)
    gold=mat('gold_edge_contacts',(.62,.43,.13),.24,.7)
    block('connector_board',root,0,y,width,6,z,1.2,.25,pcb)
    for i in range(n):
        x=-width/2+1.2+i*(width-2.4)/(n-1)
        block('gold_contact',root,x,y,width/n*.64,4,z+1.21,.04,.12,gold)

def screw(root,x,y,z):
    steel=mat('gamebit_steel',(.28,.26,.21),.32,.7)
    dark=mat('screw_recess',(.065,.065,.06),.8)
    block('screw_well',root,x,y,4.5,4.5,z,.15,2.2,dark)
    points=[(x+1.4*math.cos(i*math.pi/3),y+1.4*math.sin(i*math.pi/3)) for i in range(6)]
    plate('gamebit_screw',root,points,z+.12,.15,steel,[rect(x,y,1.1,1.1,.5)])

def nes(out,source):
    clear();bpy.ops.import_scene.gltf(filepath=str(source));bpy.context.view_layer.update()
    meshes=[o for o in bpy.context.scene.objects if o.type=='MESH']
    root=empty('nes_cartridge')
    vs=[o.matrix_world @ v.co for o in meshes for v in o.data.vertices]
    lo=Vector([min(v[i] for v in vs) for i in range(3)]);hi=Vector([max(v[i] for v in vs) for i in range(3)])
    center=(lo+hi)/2;scale=Vector((.120/(hi.x-lo.x),.018/(hi.y-lo.y),.133/(hi.z-lo.z)))
    for o in meshes:
        matrix=o.matrix_world.copy()
        for v in o.data.vertices:v.co=(matrix @ v.co-center)*scale
        o.parent=root;o.matrix_world.identity()
        for m in o.data.materials:
            bs=m.node_tree.nodes.get('Principled BSDF')
            for link in list(bs.inputs['Base Color'].links):m.node_tree.links.remove(link)
            bs.inputs['Base Color'].default_value=(.45,.45,.43,1)
            for node in m.node_tree.nodes:
                if node.type=='TEX_IMAGE' and node.image:
                    node.image.scale(512,512);node.image.pack()
    for o in list(bpy.context.scene.objects):
        if o!=root and o.type!='MESH':bpy.data.objects.remove(o,do_unlink=True)
    label(root,17,16,55,91,9.06,r=1.2)
    contacts(root,80,-63,-1,36)
    root['dimensionsMm']={'width':120,'height':133,'depth':18}
    export(out,'nes-card')

def n64(out,source):
    clear();root=empty('n64_cartridge');plastic=mat('n64_ABS',(.43,.44,.44),.44)
    for name in ['Front','Back']:
        bpy.ops.wm.stl_import(filepath=str(source/('Shell_-_'+name+'_case.stl')))
        o=bpy.context.object;o.name='n64_'+name.lower()+'_shell'
        for v in o.data.vertices:v.co=Vector((v.co.x*.001,v.co.y*.001,(v.co.z-38.2)*.001))
        import bmesh
        bm=bmesh.new();bm.from_mesh(o.data)
        bmesh.ops.remove_doubles(bm,verts=list(bm.verts),dist=.000001)
        bmesh.ops.recalc_face_normals(bm,faces=list(bm.faces))
        bm.to_mesh(o.data);bm.free()
        o.parent=root;o.data.materials.append(plastic)
        bpy.context.view_layer.objects.active=o
        mod=o.modifiers.new('coplanar surfaces','DECIMATE');mod.decimate_type='DISSOLVE';mod.angle_limit=.012
        bpy.ops.object.modifier_apply(modifier=mod.name)
        mod=o.modifiers.new('smooth mould normals','WEIGHTED_NORMAL')
    label(root,0,-.3,56.5,63,9.24,r=4.2)
    label(root,0,0,73,39,-9.24,'rear_warning',True)
    rear=empty('rear_hardware',root);rear.rotation_euler.z=math.pi
    screw(rear,-35,27,9.2);screw(rear,35,27,9.2)
    contacts(root,74,-34.6,-.6,25)
    root['dimensionsMm']={'width':116,'height':76.4,'depth':18.4}
    export(out,'n64-card')

def snes(out):
    clear();root=empty('snes_pal_cartridge')
    plastic=mat('snes_PAL_ABS',(.53,.54,.51),.47);seam=mat('shell_join',(.25,.26,.245),.6)
    dark=mat('recessed_plastic',(.33,.34,.32),.54)
    shape=rect(0,0,127,87.5,2)
    bevel(plate('rear_shell',root,shape,-10,9.82,plastic),.65,4)
    bevel(plate('front_shell',root,shape,.08,8.65,plastic),.8,4)
    band('two_piece_seam',root,shape,.22,-.18,.27,seam,True)
    # Five grip notches at each upper corner, and two long moulding boundaries.
    for sign in [-1,1]:
        band('front_panel_join',root,[(sign*43,-43),(sign*43,-.4)],.28,8.76,.03,seam)
        for i in range(5):
            block('side_grip_recess',root,sign*62,36-i*4,3.5,1.65,8.77,.035,.8,dark)
        screw(root,sign*56,-36,8.8)
    slot=rect(0,-14,74,6,2.8)
    plate('thumb_grip_recess',root,slot,8.76,.04,dark)
    for i in range(5):block('thumb_grip_rib',root,0,-16+i*.9,70,.28,8.82,.22,.12,plastic)
    bevel(block('label_recess',root,0,20,110,36,8.72,.14,3,dark),.12,2)
    label(root,0,20,108.5,34.5,8.91,r=2.9)
    for i in range(46):block('rear_horizontal_grip',root,0,-42+i*1.8,85,.6,-10.15,.16,.1,plastic)
    rear=empty('rear_print',root);rear.rotation_euler.z=math.pi
    label(rear,0,-18,77,29,10.28,'rear_warning')
    block('rear_panel',rear,0,27,48,17,10.26,.25,2,plastic)
    mark('PAT. PEND. MADE IN JAPAN',rear,0,22,10.55,1.25,plastic)
    contacts(root,83,-40,-.65,31)
    root['dimensionsMm']={'width':127,'height':87.5,'depth':20}
    export(out,'snes-card')

def build(output,nes_source,n64_source):
    out=Path(output);out.mkdir(parents=True,exist_ok=True)
    nes(out,Path(nes_source));n64(out,Path(n64_source));snes(out)
    for key,dim,cart in [('nes',(128,178,25),(120,133,18)),('snes',(178,128,32),(127,87.5,20)),('n64',(178,128,32),(116,76.4,18.4))]:
        carton(out,key,*dim,cart)
