# GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md
"""Makes a small PMTiles map (main roads, railways, water, woods, towns, place names) for OpenBM
from the public Protomaps/OpenStreetMap tiles.   make.py OUT.pmtiles MAXZOOM W,S,E,N ["Name"]"""
import sys,math,gzip,json,time
from concurrent.futures import ThreadPoolExecutor,ProcessPoolExecutor
import mapbox_vector_tile as mvt
from pmtiles.reader import Reader
from pmtiles.writer import Writer
from pmtiles.tile import zxy_to_tileid,TileType,Compression
from shapely.geometry import LineString
from src import rng
KEEP={'highway':0,'major_road':0,'rail':0}
LAND={'residential':9,'wood':7,'forest':7,'park':10,'national_park':7,'nature_reserve':9,'aerodrome':9}
def trim(z,raw):
    d=mvt.decode(gzip.decompress(raw),default_options={'y_coord_down':True}); out=[]
    def add(name,feats):
        if feats: out.append({'name':name,'features':feats})
    def geo(f,t): return f['geometry']['type'].endswith(t)
    ext=4096
    P=lambda l:[f for f in d.get(l,{'features':[]})['features']]
    add('earth',[{'geometry':f['geometry'],'properties':{}} for f in P('earth') if geo(f,'Polygon')])
    lu=[]
    for f in P('landuse')+P('landcover'):
        k=f['properties'].get('kind')
        if k in LAND and z>=LAND[k] and geo(f,'Polygon'):
            g=big(f['geometry'],6000 if z<11 else 3500,14)
            if g: lu.append({'geometry':g,'properties':{'kind':'wood' if k in('forest',) else k}})
    add('landuse',lu)
    w=[]
    for f in P('water'):
        if geo(f,'Polygon'):
            g=big(f['geometry'],400,5)
            if g: w.append({'geometry':g,'properties':{'kind':'water'}})
        elif geo(f,'LineString') and f['properties'].get('kind')=='river': w.append({'geometry':thin(f['geometry']),'properties':{'kind':'river'}})
    add('water',w)
    r=[]
    for f in P('roads'):
        p=f['properties']
        if p.get('kind') not in KEEP or not geo(f,'LineString'): continue
        if p['kind']=='rail' and (p.get('kind_detail')!='rail' or p.get('service')): continue
        q={'kind':p['kind'],'kind_detail':str(p.get('kind_detail','')).replace('_link','')}
        if p.get('ref') and z>=8: q['ref']=p['ref']
        r.append({'geometry':thin(f['geometry']),'properties':q})
    add('roads',r)
    pl=[]
    for f in P('places'):
        p=f['properties']
        if p.get('kind')!='locality' or not (p.get('name:en') or p.get('name')) or not geo(f,'Point'): continue
        pl.append({'geometry':f['geometry'],'properties':{'kind':'locality','kind_detail':p.get('kind_detail',''),'name':p.get('name:en') or p['name'],'population_rank':int(p.get('population_rank',0))}})
    add('places',pl)
    return gzip.compress(mvt.encode(out,default_options={'extents':ext,'y_coord_down':True}),9) if out else None
def thin(g):
    ls=[g['coordinates']] if g['type']=='LineString' else g['coordinates']
    return {'type':'MultiLineString','coordinates':[ring(l,3) for l in ls]}
def area(r): return abs(sum(r[i][0]*r[i-1][1]-r[i-1][0]*r[i][1] for i in range(len(r))))/2
def ring(r,t):
    """Straighten small wiggles. Edges on the tile border stay put, so neighbouring tiles still meet."""
    g=LineString(r).simplify(t,preserve_topology=False).coords
    return [(round(x),round(y)) for x,y in g]
def big(g,m,t):
    ps=[g['coordinates']] if g['type']=='Polygon' else g['coordinates']; out=[]
    for p in ps:
        if area(p[0])<=m: continue
        q=[ring(h,t) for i,h in enumerate(p) if i==0 or area(h)>m]
        q=[h for i,h in enumerate(q) if len(h)>3]
        if q and area(q[0])>m/2: out.append(q)
    return {'type':'MultiPolygon','coordinates':out} if out else None
def ty(lat,z): return int((1-math.asinh(math.tan(math.radians(lat)))/math.pi)/2*2**z)
def main():
    out,mz=sys.argv[1],int(sys.argv[2]); w,s,e,n=map(float,sys.argv[3].split(',')); name=sys.argv[4] if len(sys.argv)>4 else 'OpenBM map'
    leaf={}
    def get(o,k):
        if o<500_000_000 or k>3_000_000:
            if (o,k) not in leaf: leaf[(o,k)]=rng(o,k)
            return leaf[(o,k)]
        return rng(o,k)
    rd=Reader(get); rd.header()
    want=sorted((zxy_to_tileid(z,x,y),z,x,y) for z in range(4,mz+1) for x in range(int((w+180)/360*2**z),int((e+180)/360*2**z)+1) for y in range(ty(n,z),ty(s,z)+1))
    print(len(want),'tiles',flush=True); t=time.time(); got=0; done=0
    with open(out,'wb') as f,ThreadPoolExecutor(48) as net,ProcessPoolExecutor() as cpu:
        W=Writer(f)
        for i in range(0,len(want),384):
            part=want[i:i+384]; raws=list(net.map(lambda q:rd.get(q[1],q[2],q[3]),part))
            got+=sum(len(r or b'') for r in raws)
            res=list(cpu.map(trim,[q[1] for q,r in zip(part,raws) if r],[r for r in raws if r],chunksize=8)); it=iter(res)
            for q,r in zip(part,raws):
                if r:
                    o=next(it)
                    if o: W.write_tile(q[0],o); done+=len(o)
            print(i+len(part),got>>20,'MB in',done>>20,'MB out',int(time.time()-t),'s',flush=True)
        E=lambda v:int(v*1e7)
        W.finalize({'tile_type':TileType.MVT,'tile_compression':Compression.GZIP,'min_zoom':4,'max_zoom':mz,'min_lon_e7':E(w),'min_lat_e7':E(s),'max_lon_e7':E(e),'max_lat_e7':E(n),'center_zoom':7,'center_lon_e7':E((w+e)/2),'center_lat_e7':E((s+n)/2)},
          {'name':name,'attribution':'© OpenStreetMap contributors','description':'Main roads and places, trimmed from the Protomaps basemap for OpenBM. Open Database License.','type':'baselayer'})
if __name__=='__main__': main()
