"""Western single-disc GameCube keep case, dimensions in mm. Use only in a disposable Blender scene."""
from pathlib import Path
import runpy
from math import cos, pi, sin

def tray_relief(cx):
    vertices, faces = [], []

    def quad(a, b, c, d):
        faces.extend(((a, b, c), (a, c, d)))

    def wall(loop, inward=False):
        start, n = len(vertices), len(loop)
        for z in (1.1, 1.31):
            vertices.extend((cx + x, y - 77, z) for x, y in loop)
        for i in range(n):
            a, b = start + i, start + (i + 1) % n
            if inward:
                a, b = b, a
            quad(a, b, b + n, a + n)
        return start

    for radius, n in ((9.09, 48), (2.40, 24)):
        angles = [2 * pi * i / n for i in range(n)]
        outer = wall([(radius * cos(a), radius * sin(a)) for a in angles])
        inner = wall([((radius - 1.1) * cos(a), (radius - 1.1) * sin(a)) for a in angles], inward=True)
        for i in range(n):
            j = (i + 1) % n
            quad(outer + i, inner + i, inner + j, outer + j)
            quad(outer + i + n, outer + j + n, inner + j + n, inner + i + n)

    for side in (-1, 1):
        for y, half in ((-4, 10), (0, 13.72), (4, 10)):
            loop = []
            for end in (1, -1):
                for i in range(7):
                    a = pi * (i / 6 - .5)
                    loop.append((side * 26 + end * (half + .6 * cos(a)), y + end * .6 * sin(a)))
            base = wall(loop)
            top = base + len(loop)
            for i in range(1, len(loop) - 1):
                faces.extend(((base, base + i + 1, base + i), (top, top + i, top + i + 1)))
    return vertices, faces

def moulding(name, parent, x, y, a, b, section, material, taper=0):
    """Revolve a closed (radius, elevation) cross section into a rib with drafted ends."""
    n = max(6, round((b-a)/2.2)); verts=[]; faces=[]
    for i in range(n+1):
        for r,z in section:
            inset = taper*(r-section[0][0])
            ang = radians(a+inset+(b-a-2*inset)*i/n)
            verts.append((x+r*cos(ang), y+r*sin(ang), z))
    k=len(section)
    for i in range(n):
        for j in range(k):
            q=(j+1)%k
            faces.append((i*k+j,i*k+q,(i+1)*k+q,(i+1)*k+j))
    faces.extend([tuple(reversed(range(k))),tuple(n*k+j for j in range(k))])
    return mesh(name,parent,verts,faces,material)

def free_clip(parent,x,y,m):
    # Cantilever cut out of the lid. The free end is rounded in plan and
    # curls up over the booklet; the daylight under its lip is a through-cut.
    verts=[]; faces=[]
    for dx,z,half in [(0,1.0,5.9),(1.0,2.3,5.9),(2.7,4.9,5.9),(4.3,5.4,5.9),
                       (7,5.4,5.9),(11,4.65,5.9),(16,3.7,5.9),(20,3.65,5.85),
                       (22.5,4.15,5.7),(24,4.8,5.2),(25,5.25,4.1),(25.6,5.45,2.7)]:
        for yy,dz in ((-half,0),(half,0),(half,.72),(-half,.72)): verts.append((x+dx,y+yy,z+dz))
    n=len(verts)
    for i in range(0,n-4,4):
        for k in range(4): faces.append((i+k,i+4+k,i+4+(k+1)%4,i+(k+1)%4))
    faces.extend([(3,2,1,0),tuple(n-4+j for j in range(4))])
    mesh('curled_booklet_retainer',parent,verts,faces,m)

def spine_print(sp,text,x,y,size,m):
    mark(text,sp,x,y,.89,size,m)
    o=next(obj for obj in sp.children if obj.name=='moulded_'+text)
    o.data.bevel_depth=0; o.data.resolution_u=3
    from mathutils import Matrix
    o.rotation_euler=(Matrix.Rotation(-pi/2,4,'Y') @ o.rotation_euler.to_matrix().to_4x4()).to_euler()

def build_gamecube(out, blend):
    globals().update({k: v for k, v in runpy.run_path(str(Path(__file__).with_name('blender-retail.py'))).items() if not k.startswith('__')})
    clear()
    out=Path(out); cx,cy=-6,-14
    root,body,sp,lid=rig('gc-retail',135,190,14,(cx,cy,3.50))
    resin=mat('black polypropylene',(.014,.015,.017),.74)
    edge=mat('polished moulded lip',(.023,.025,.027),.54)
    pad=mat('fine grained finger relief',(.010,.011,.012),.8)
    stamp=mat('satin tool engraving',(.033,.035,.037),.54)
    film=mat('sleeve edge',(.27,.29,.32),.28,alpha=.19)
    for p,center,direction in ((body,0,1),(lid,-67.5,-1)):
        outer=center+direction*66
        holes=[rect(outer-direction*5,yy,6.7,6.5,.38) for yy in (-84,-49,49,84)]
        if p==lid: holes += [rect(-107.4,y,26.7,13.2,2.6) for y in (-73,73)]
        plate('back_shell' if p==body else 'front_shell',p,rect(center,0,134.6,190,1.9),0,1.1,resin,holes)
        band('perimeter_bead',p,rect(center,0,132.1,187.5,1.8),1,.87,1.15,edge,True)
        # Keep the outward catches and rectangular openings of the DOL-007.
        # Its mating wall turns behind those catches, at the end of each panel.
        top = [(-66.7,93),(-56,93.6),(49,93.6),(52,92.2),(61.8,92.2),
               (62.8,91.9),(63.4,91.2),(63.6,90.2)]
        path = top + [(x,-y) for x,y in reversed(top)]
        mating_rim(p,path,center,direction,14,edge)
        for sign in (-1,1):
            block('clear_sleeve_weld',p,center,sign*93.6,131,.62,-.15,.14,.23,film)
        block('channel_inside_wall',p,outer-direction*13,0,.9,182,1,3.8,.3,resin)
        for y,h in [(-69,24),(0,89),(69,24)]:
            block('free_edge_wall',p,outer,y,1.5,h,1,5.94,.55,edge)
        for yy in (-84,-49,49,84):
            for x in [outer-direction*10.2,outer-direction*.8]:
                block('catch_foot',p,x,yy,1.2,8,1,4.1,.35,edge)
            block('catch_bridge' if p==body else 'closing_snap',p,outer-direction*5.5,yy,10.4,1.6,4.4,1.4,.38,edge)
    for y in (-73,73): free_clip(lid,-121,y,edge)
    slots=[rect(x,y,1.08,11,.4) for x in (-9.1,-4.7) for y in (-81,81)]
    plate('flexible_spine',sp,rect(-7,0,13.1,189,1.1),0,.84,resin,slots)
    for x in (-13.65,-.35):
        block('living_hinge',sp,x,0,.84,187,.03,.51,.3,resin)
        block('spine_stiffener',sp,x+(.95 if x<-7 else -.95),0,.87,185,.84,1.8,.35,edge)
    for string,x,y,size in [('MODEL No. DOL-007',-7,-2,2.65),
                            ('PAT. 5,850,752',-9.0,-54,2.15),('PAT. 5,988,376',-5.2,-54,2.15)]:
        spine_print(sp,string,x,y,size,stamp)
    # Optical well: divided at the four grip positions. Each rib has an outer bevel,
    # a vertical shoulder and a lower shelf under the rim of the 80 mm disc.
    for a,b in ((-40,40),(140,220),(67,113),(247,293)):
        short=(b-a)<60
        section=[(38.2,1.08),(45.8 if short else 46.8,1.08),(46 if short else 47,2.4),
                 (45 if short else 46.1,3.55),(41.2,4.0),(40.6,3.7),(40.3,2.89),(38.2,2.89)]
        moulding('short_trapezoid_stop' if short else 'crescent_disc_rib',body,cx,cy,a,b,section,edge,-.22 if short else .07)
    for angle in (48,132,228,312):
        a=radians(angle); px=cx+42.1*cos(a); py=cy+42.1*sin(a)
        contour=[(px+x*cos(a)-y*sin(a),py+x*sin(a)+y*cos(a)) for x,y in rect(0,0,10.4,13.6,3.3)]
        plate('finger_pad',body,contour,1.06,.19,pad)
    moulding('circular_center_rest',body,cx,cy,0,360,[(6.2,1.05),(18.6,1.05),(18.6,2.2),(17.9,2.85),(8.1,2.85),(6.2,2.2)],edge)
    for a in (4,94,184,274):
        moulding('slotted_hub_petals',body,cx,cy,a,a+70,[(5.6,1.1),(7.0,1.1),(7.05,3.88),(7.48,4.26),(7.34,4.75),(6.65,5.22),(5.65,5.25)],edge,.4)
    # Card slides upward under two short overhanging flanges. No card ships in the case.
    x=cx; y=69
    band('memory_card_backstop',body,[(x-18,y-9),(x-18,y+11),(x-17,y+12),(x+17,y+12),(x+18,y+11),(x+18,y-9)],1.45,1.05,4.6,edge)
    for sign in (-1,1):
        xx=x+sign*18
        block('memory_card_clip_heel',body,xx,y-4.8,2.5,11.8,1,4.4,.8,edge)
        block('memory_card_overhang',body,xx-sign*1.1,y-5,4,11.6,4.7,1,.75,edge)
    plate('card_bottom_stop',body,[(x-17,y-28),(x+17,y-28),(x+13.6,y-31),(x-13.6,y-31)],1.08,2.45,edge)
    vertices, faces = tray_relief(cx)
    engraving = mesh('case_body_inside_' + stamp.name, body, vertices, faces, stamp)
    engraving.data.name = 'moulded_disc_ribs'
    # Consistent exterior normals for bevels, drafted ribs and the cantilevers.
    # glTF/Three uses these for lighting; Blender's solid review is two-sided.
    import bmesh
    for o in bpy.context.scene.objects:
        if o.type!='MESH': continue
        bm=bmesh.new(); bm.from_mesh(o.data)
        bmesh.ops.recalc_face_normals(bm,faces=bm.faces[:])
        bm.to_mesh(o.data); bm.free(); o.data.update()
    sp.rotation_euler.z=pi/2; lid.rotation_euler.z=pi/2
    bpy.context.preferences.filepaths.save_version=0
    save_clamshell_review(blend)
    # The master keeps each part editable. In the runtime file only the two
    # joints move: batch fixed parts so the handheld doesn't submit every letter.
    bpy.context.scene.frame_set(1)
    interior=('curled_', 'finger_pad', 'slotted_hub', 'crescent_', 'short_trapezoid',
              'circular_center', 'memory_card', 'card_bottom', 'moulded_', 'case_body_inside_')
    groups={}
    for parent in (body,sp,lid):
        for obj in list(parent.children):
            if obj.type not in ('MESH','FONT'): continue
            hidden=obj.name.startswith(interior)
            if hidden: obj['interiorOnly']=True
            if obj.name.startswith('slotted_hub'): continue
            groups.setdefault((parent,hidden,obj.data.materials[0].name),[]).append(obj)
    for (parent,hidden,material),objects in groups.items():
        if len(objects)<2: continue
        bpy.ops.object.select_all(action='DESELECT')
        for obj in objects: obj.select_set(True)
        bpy.context.view_layer.objects.active=objects[0]
        bpy.ops.object.convert(target='MESH')
        bpy.ops.object.join()
        joined=bpy.context.view_layer.objects.active
        joined.name=parent.name+('_inside_' if hidden else '_outer_')+material
        if hidden: joined['interiorOnly']=True
    export(out,'gc-retail')
