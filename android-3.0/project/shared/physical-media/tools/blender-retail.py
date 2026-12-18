"""Run build_retail(output_dir, umd_download_glb) in a dedicated Blender 4.5 scene.
Deletes only objects in that working scene. Dimensions below in mm, XY upright with +Z toward player."""
import bpy, math, json, hashlib
from pathlib import Path
from mathutils import Vector, geometry
from math import sin, cos, pi, radians

def clear():
    for o in list(bpy.context.scene.objects): bpy.data.objects.remove(o, do_unlink=True)
    bpy.data.orphans_purge(do_recursive=True)

def bco(p): return (p[0]*.001,-p[2]*.001,p[1]*.001)
def empty(name, parent=None, loc=(0,0,0)):
    o=bpy.data.objects.new(name,None); bpy.context.collection.objects.link(o)
    o.parent=parent; o.location=bco(loc); return o

def mat(name,c,rough=.42,metal=0,alpha=1):
    m=bpy.data.materials.new(name); m.diffuse_color=(*c,alpha); m.use_nodes=True
    p=m.node_tree.nodes.get('Principled BSDF')
    for key,v in [('Base Color',(*c,1)),('Roughness',rough),('Metallic',metal),('Alpha',alpha)]:p.inputs[key].default_value=v
    return m

def mesh(name,parent,vs,fs,material,uv=None,smooth=False):
    m=bpy.data.meshes.new(name); m.from_pydata([bco(v) for v in vs],[],fs); m.materials.append(material); m.update()
    if uv:
        u=m.uv_layers.new(name='UVMap')
        for l in m.loops:u.data[l.index].uv=uv[l.vertex_index]
    if smooth:
        for f in m.polygons:f.use_smooth=True
    o=bpy.data.objects.new(name,m);bpy.context.collection.objects.link(o);o.parent=parent
    return o

def rect(cx,cy,w,h,r):
    out=[]
    for x,y,a in [(w/2-r,h/2-r,0),(-w/2+r,h/2-r,90),(-w/2+r,-h/2+r,180),(w/2-r,-h/2+r,270)]:
        for i in range(7):
            ang=radians(a+i*15);out.append((cx+x+r*cos(ang),cy+y+r*sin(ang)))
    return out

def inside(x,y,pts):
    inside_=False
    for (a,b),(c,d) in zip(pts,pts[1:]+pts[:1]):
        if (b>y)!=(d>y) and x<(c-a)*(y-b)/(d-b)+a:inside_=not inside_
    return inside_

def plate(name,parent,outer,z,h,material,holes=()):
    loops=[outer]+list(holes); pts=[]; edges=[]
    for path in loops:
        k=len(pts);pts.extend(path);edges.extend((k+i,k+(i+1)%len(path)) for i in range(len(path)))
    xy,_,tris,*_=geometry.delaunay_2d_cdt([Vector(p) for p in pts],edges,[],0,1e-5)
    n=len(xy);faces=[]
    for t in tris:
        x,y=(sum(xy[i][k] for i in t)/len(t) for k in (0,1))
        if inside(x,y,outer) and not any(inside(x,y,hole) for hole in holes):
            faces.extend([tuple(reversed(t)),tuple(n+i for i in t)])
    for index,path in enumerate(loops):
        ids=[min(range(n),key=lambda i:(xy[i]-Vector(p)).length_squared) for p in path]
        if index:ids.reverse()
        for a,b in zip(ids,ids[1:]+ids[:1]):faces.append((a,b,b+n,a+n))
    return mesh(name,parent,[(v.x,v.y,zz) for zz in (z,z+h) for v in xy],faces,material)

def block(name,parent,x,y,w,h,z,d,r,m):
    return plate(name,parent,rect(x,y,w,h,min(r,w*.47,h*.47)),z,d,m)

def band(name,parent,points,width,z,height,m,closed=False):
    vs=[]; fs=[]; n=len(points)
    for i,(x,y) in enumerate(points):
        p=points[(i-1)%n] if closed or i else points[0];q=points[(i+1)%n] if closed or i<n-1 else points[-1]
        dx=q[0]-p[0];dy=q[1]-p[1];l=math.hypot(dx,dy);nx=-dy/l;ny=dx/l
        for a,b in [(-width/2,z),(width/2,z),(width/2,z+height),(-width/2,z+height)]:vs.append((x+nx*a,y+ny*a,b))
    for i in range(n if closed else n-1):
        j=(i+1)%n
        for k in range(4):fs.append((4*i+k,4*j+k,4*j+(k+1)%4,4*i+(k+1)%4))
    if not closed:fs.extend([(3,2,1,0),tuple(4*(n-1)+k for k in range(4))])
    return mesh(name,parent,vs,fs,m)
def arc(name,p,x,y,r,a,b,w,z,h,m):
    n=max(8,int(abs(b-a)/3))
    band(name,p,[(x+r*cos(radians(a+(b-a)*i/n)),y+r*sin(radians(a+(b-a)*i/n))) for i in range(n+1)],w,z,h,m)
def tongue(name,p,x,y,length,width,m):
    # Wraps out from the wall, over the booklet, and curls back towards the paper at its rounded free end.
    section=[(0,.95),(0,4.6),(.07,5.5),(.18,5.9),(.32,5.7),(.45,4.1),(.60,3.65),(.77,3.9),(.91,4.25),(1,4.55)]
    vs=[];fs=[]
    for t,z in section:
        hw=width*.5*(1-.22*t**5)
        for yy,dz in [(-hw,0),(hw,0),(hw,.7),(-hw,.7)]:vs.append((x+length*t,y+yy,z+dz))
    for i in range(len(section)-1):
        for k in range(4):fs.append((4*i+k,4*(i+1)+k,4*(i+1)+(k+1)%4,4*i+(k+1)%4))
    fs.extend([(3,2,1,0),tuple(len(vs)-4+i for i in range(4))]);mesh(name,p,vs,fs,m)
def mark(text,parent,x,y,z,size,m):
    c=bpy.data.curves.new('emboss','FONT');c.body=text;c.size=size*.001;c.align_x='CENTER';c.align_y='CENTER';c.extrude=.00008;c.bevel_depth=.000035;c.resolution_u=4
    o=bpy.data.objects.new('moulded_'+text,c);bpy.context.collection.objects.link(o);o.parent=parent;o.location=bco((x,y,z));o.rotation_euler.x=pi/2;c.materials.append(m)

def rig(key,w,h,d,home,margin=2):
    root=empty(key);body=empty('case_body',root);sp=empty('case_spine',root,(-w/2,0,0));lid=empty('case_lid',sp,(-d,0,0))
    root['dimensionsMm']={'width':w,'height':h,'depth':d};root['closedAngles']={'case_lid':pi/2,'case_spine':pi/2}
    root['mediaHomeM']=[v*.001 for v in home]
    for n,p,x,ww in [('front',lid,-w/2,w-margin*2),('back',body,0,w-margin*2),('spine',sp,-d/2,d-1)]:
        root[n+'Plane']={'parent':p.name,'center':[x*.001,0,-.00018],'size':[ww*.001,(h-margin*2)*.001],'normal':'-Z'}
    return root,body,sp,lid
def export(out,name):
    bpy.context.view_layer.update()
    bpy.ops.export_scene.gltf(filepath=str(out/(name+'.glb')),export_format='GLB',export_extras=True,export_animations=False,export_apply=True,export_yup=True,export_cameras=False,export_lights=False)

def mating_rim(parent, path, cx, direction, depth, material):
    """Sweep the tray tongue or matching lid rebate along the three unhinged edges.

    path runs clockwise from the upper hinge corner in tray coordinates (mm).
    The lid mirrors it across its own pivot. Both halves retain their own walls
    throughout the opening animation; only the hidden tongue crosses the seam.
    """
    mid = depth / 2
    if direction == 1:
        section = [(0,1), (1.45,1), (1.45,mid+.65), (.88,mid+.65),
                   (.8,mid+.54), (.8,mid-.055), (.18,mid-.055), (0,mid-.22)]
    else:
        section = [(0,1), (1.45,1), (1.45,mid-.83), (.68,mid-.83),
                   (.68,mid-.055), (.18,mid-.055), (0,mid-.22)]
    vertices, faces = [], []
    for i,(x,y) in enumerate(path):
        px,py = path[max(0,i-1)]
        qx,qy = path[min(len(path)-1,i+1)]
        length = math.hypot(qx-px,qy-py)
        nx,ny = (qy-py)/length, (px-qx)/length
        for inset,z in section:
            vertices.append((cx + direction*(x+nx*inset), y+ny*inset, z))
    count = len(section)
    for i in range(len(path)-1):
        for j in range(count):
            a,b = i*count+j, i*count+(j+1)%count
            faces.append((a,b,b+count,a+count))
    faces.extend([tuple(reversed(range(count))), tuple(range(len(vertices)-count,len(vertices)))])
    if direction == 1:
        faces = [tuple(reversed(face)) for face in faces]
    return mesh('tray_mating_tongue' if direction==1 else 'lid_mating_rebate',parent,vertices,faces,material)

def keep_case_rim(w,h,grip_inset):
    # Rounded corners and a shallow scoop behind the existing thumb lip.
    end,outer,r = h/2-.9,w/2-.8,2.1
    top = [(-w/2+.65,end), (outer-r,end)]
    for i in range(1,9):
        angle = pi/2*(1-i/8)
        top.append((outer-r+r*cos(angle), end-r+r*sin(angle)))
    top.extend([(outer,h*.18), (outer-.25*grip_inset,h*.16),
                (outer-.85*grip_inset,h*.14), (outer-grip_inset,h*.12)])
    return top + [(x,-y) for x,y in reversed(top)]

def clamshell(out,key):
    clear()
    wii=key in ('wii','wiiu')
    w,h,d=(135,190,14) if wii else (104,177,14)
    name=key+'-retail'
    root,body,sp,lid=rig(name,w,h,d,(0,0,3.7 if wii else 4.9))
    if key=='wiiu':
        # Approximate cyan-blue polypropylene from Nintendo's empty replacement case.
        resin=mat('blue polypropylene',(0,.328,.610),.38)
        edge=mat('moulded edges',(.003,.351,.639),.31)
    else:
        resin=mat('white polypropylene' if wii else 'frosted polypropylene',(1,1,1) if wii else (.69,.74,.77),.38,alpha=1 if wii else .69)
        edge=mat('moulded edges',(1,1,1) if wii else (.76,.80,.81),.31,alpha=1 if wii else .87)
    if wii:
        for plastic,fill in ((resin,.09),(edge,.24)):
            shader=plastic.node_tree.nodes.get('Principled BSDF')
            color=shader.inputs['Base Color'].default_value
            shader.inputs['Emission Color'].default_value=(*(channel*fill for channel in color[:3]),1)
            shader.inputs['Emission Strength'].default_value=1
    film=mat('sleeve weld',(.88,.9,.91),.2,alpha=.25)
    for side,cx in [(body,0),(lid,-w/2)]:
        holes=[]
        if wii and side==body:
            holes=[rect(i*6.7,0,2,32,.94) for i in [-1,1]]
        plate('panel',side,rect(cx,0,w-.45,h,2.2),0,1,resin,holes)
        # Rounded nesting rim, short hinge-side rail, interrupted free-edge grip and corner latch stops.
        band('perimeter_bead',side,rect(cx,0,w-2,h-2,2),1,.8,1.6,edge,True)
        outer=cx+(w/2-1.45)*(1 if side==body else -1)
        mating_rim(side,keep_case_rim(w,h,2.3 if wii else 1.8),cx,1 if side==body else -1,d,edge)
        for sign in [-1,1]:
            block('snap_hook',side,outer+(-1 if side==body else 1)*.95,sign*h*.19,2.1,6,4.9,1.2,.6,edge)
            block('sleeve_heat_seal',side,cx,sign*(h/2-1.2),w-5,.6,-.17,.14,.2,film)
        band('finger_lip',side,[(outer,-h*.12),(outer,0),(outer,h*.12)],1.3,.8,2.2,edge)
    block('spine_web',sp,-d/2,0,d-1,h-.5,0,.85,1,resin)
    for x in [-d+.5,-.5]:block('living_hinge',sp,x,0,.95,h-2,.03,.49,.45,resin)
    if wii:
        for y in [-75,75]:tongue('manual_spring',lid,-w+2,y,26,13,edge)
        for a,b in [(16,57),(73,164),(194,244),(258,344)]:
            arc('disc_well_outer_lip',body,0,0,62.4,a,b,3.1,1,3,edge)
            arc('disc_well_stepped_wall',body,0,0,60.9,a,b,1.1,1,1.35,edge)
        for sign in [-1,1]:
            block('hub_cantilever',body,0,sign*10.6,11,13,1,1.85,1.3,edge)
            arc('split_push_hub',body,0,0,6.95,12 if sign==1 else 192,168 if sign==1 else 348,1.65,1.75,3.5,edge)
        arc('centre_disc_rest',body,0,0,17,0,359,1.1,1,1.65,edge)
    else:
        # The PSP tray follows the caddy outline: round crown, straight flanks and a much flatter lower arc.
        outline=[(33*cos(i*pi/80),33*sin(i*pi/80)) for i in range(81)]
        outline+= [(-33,-20),(-31,-26),(-24,-29),(-11,-31),(0,-32),(11,-31),(24,-29),(31,-26),(33,-20)]
        band('umd_cradle',body,outline,1.8,1,3.2,edge,True)
        for x in [-15,15]:block('umd_guide_rail',body,x,-1,1.35,56,1,1,.58,edge)
        for y in [-32,33]:block('umd_retaining_tooth',body,0,y,8,2.5,3.8,1.4,.85,edge)
        arc('hub_horseshoe',body,0,0,5.8,-18,198,1.5,1,2.4,edge)
        for x in [-5.5,5.5]:block('hub_leg',body,x,-3.2,1.4,7,1,2.4,.6,edge)
        block('clip_root',lid,-w+2.2,-12,2.6,18,1,3.1,.7,edge)
        plate('manual_clip_slotted_tongue',lid,rect(-w+13,-12,23,17,2.8),3.45,.82,edge,[rect(-w+13,-12,16,4.1,1.9)])
    sp.rotation_euler.z=pi/2;lid.rotation_euler.z=pi/2
    export(out,name)


def read_mesh(o):
    m=o.data;vs=[tuple(o.matrix_world@v.co) for v in m.vertices]
    return vs,[tuple(f.vertices) for f in m.polygons]

def umd_asset(out,path):
    clear();bpy.ops.import_scene.gltf(filepath=str(path))
    parts={o.name:read_mesh(o) for o in bpy.context.scene.objects if o.type=='MESH'}
    badge=next(o for o in bpy.context.scene.objects if o.name.startswith('Cylinder.005_'))
    badge_mesh=badge.data.copy();badge_world=badge.matrix_world.copy()
    for o in list(bpy.context.scene.objects):bpy.data.objects.remove(o,do_unlink=True)
    root=empty('media')
    white=mat('welded white UMD caddy',(.87,.85,.82),.35)
    clear_plastic=mat('polycarbonate window',(.88,.92,.95),.22,alpha=.17)
    silver=mat('optical aluminium',(.71,.74,.80),.23,.48)
    hub=mat('stamped metal hub',(.65,.66,.68),.28,.72)
    # Turn the printed side forward, leaving the scanning aperture on the reverse. Geometry in world coordinates.
    for key,(vs,fs) in parts.items():
        if '.005_' in key:continue  # The centre cap belongs to the caddy.
        m=white if key.startswith('Cube') else clear_plastic if '.001_' in key or '.003_' in key else silver if '.002_' in key or '.006_' in key else hub
        mesh(key.split('_Material')[0],root,[(-x*14.33,(z+.09)*14.33,y*14.33) for x,y,z in vs],fs,m)
    for v in badge_mesh.vertices:
        x,y,z=badge_world@v.co;v.co=bco((-x*14.33,(z+.09)*14.33,y*14.33))
    shell=next(o for o in root.children if o.data.materials[0]==white)
    badge=bpy.data.objects.new('umd_medallion',badge_mesh);bpy.context.collection.objects.link(badge);badge.parent=shell
    cap=mat('plain caddy medallion',(.97,.97,.95),.61)
    badge_mesh.materials.clear();badge_mesh.materials.append(cap)
    # Printed side of the moving optical disc. Keep the clear shell border and the centre hub visible.
    vs=[];fs=[];uv=[]
    for i in range(97):
        a=i*2*pi/96
        for r in (7.4,28.7):
            x=r*cos(a);y=r*sin(a);vs.append((x,y+1.29,2.15));uv.append((.5+x/57.4,.5+y/57.4))
    for i in range(96):fs.append((i*2,i*2+1,i*2+3,i*2+2))
    mesh('media_label',root,vs,fs,mat('disc print',(.92,.91,.88)),uv)
    export(out,'psp-umd')

def build_retail(output,umd):
    if hashlib.sha256(Path(umd).read_bytes()).hexdigest()!='e1035641671794374648d65049fa813ab0e93a2373caa4a69f9939153becc3be':
        raise ValueError('Unexpected source: '+str(umd))
    out=Path(output)
    for key in ('wii','wiiu','psp'):clamshell(out,key)
    umd_asset(out,umd)


def save_clamshell_review(file):
    """After clamshell(), save the editable master at the open pose, with its original independent mouldings."""
    from mathutils import Quaternion
    for name in ('case_lid','case_spine'):
        o=bpy.data.objects[name]
        for frame,ang in ((1,pi/2),(40,pi/4),(80,0)):
            o.rotation_euler.z=ang;o.keyframe_insert(data_path='rotation_euler',frame=frame)
    scene=bpy.context.scene;scene.frame_end=80;scene.frame_set(80)
    for screen in bpy.data.screens:
        for area in screen.areas:
            if area.type=='VIEW_3D':
                space=area.spaces.active;space.clip_start=.0001
                space.region_3d.view_rotation=Quaternion((1,0,0),radians(86))
                space.region_3d.view_location=(-.063,0,0);space.region_3d.view_distance=.36
                space.shading.color_type='MATERIAL';space.shading.show_cavity=True
    bpy.ops.wm.save_as_mainfile(filepath=str(file),compress=True,copy=True)
