# Writes the STLs, plate.json and config.json of fixtures/3mf/dragon-orca.3mf (two objects, three filaments) into the directory given as argument.
# Then, in the iOS simulator (native/build/ios-sim must have `ninja pk_plate_slice`):
#   xcrun simctl spawn <sim> .../pk_plate_slice --export3mf <work dir> <dir>/plate.json <dir>/config.json - <dir>/dragon.3mf
# Check with: pk_plate_slice --load3mf <work dir> <dir>/dragon.3mf <out dir>  (manifest.tsv + manifest.tsv.json, see pocketknife.h pk_load_3mf).
import struct,sys,json
def cube(path,x0,y0,z0,s):
    v=[(x0+a*s,y0+b*s,z0+c*s) for a in (0,1) for b in (0,1) for c in (0,1)]
    idx=lambda a,b,c:a*4+b*2+c
    quads=[((0,0,0),(0,1,0),(0,1,1),(0,0,1)),((1,0,0),(1,0,1),(1,1,1),(1,1,0)),((0,0,0),(0,0,1),(1,0,1),(1,0,0)),((0,1,0),(1,1,0),(1,1,1),(0,1,1)),((0,0,0),(1,0,0),(1,1,0),(0,1,0)),((0,0,1),(0,1,1),(1,1,1),(1,0,1))]
    tris=[]
    for q in quads:
        p=[v[idx(*c)] for c in q]
        tris+= [(p[0],p[1],p[2]),(p[0],p[2],p[3])]
    with open(path,'wb') as f:
        f.write(b'\0'*80);f.write(struct.pack('<I',len(tris)))
        for t in tris:
            f.write(struct.pack('<3f',0,0,0))
            for p in t:f.write(struct.pack('<3f',*p))
            f.write(b'\0\0')
d=sys.argv[1]
cube(d+'/body.stl',-10,-10,0,20)
cube(d+'/eyes.stl',-5,-5,20,10)
cube(d+'/base.stl',-15,-15,-4,4)
plate={"objects":[
 {"name":"Dragon","parts":[{"mesh":d+"/body.stl","name":"Body","filament":1},{"mesh":d+"/eyes.stl","name":"Eyes","filament":3}],"instances":[{"position":[100,100,4],"rotation":[0,0,0],"scale":[1,1,1]}]},
 {"name":"Base","parts":[{"mesh":d+"/base.stl","name":"Plinth","filament":2}],"instances":[{"position":[140,100,4],"rotation":[0,0,0],"scale":[1,1,1]}]}]}
json.dump(plate,open(d+'/plate.json','w'))
cfg={"filament_diameter":["1.75"]*3,"filament_colour":["#F3F4F6","#15803D","#FACC15"],"filament_type":["PLA","PLA","PETG"],
 "filament_settings_id":["Bambu PLA Basic @BBL X1C","Bambu PLA Matte @BBL X1C","Generic PETG"],"filament_ids":["GFA00","GFA01","GFG99"]}
json.dump(cfg,open(d+'/config.json','w'))
