import base64, json, os, sys
d = sys.argv[1]
names = ["kla_knuckle", "kla_sword", "kla_mace", "kla_scythe"]
models = {}
for n in names:
    models[n] = {
        "json": json.load(open(os.path.join(d, n + ".json"), encoding="utf-8")),
        "png": "data:image/png;base64," + base64.b64encode(open(os.path.join(d, n + ".png"), "rb").read()).decode(),
    }
html = """<!doctype html><html><head><meta charset=utf-8><title>Kla Weapons Preview</title>
<style>body{margin:0;background:#2b2f36;color:#ddd;font:13px sans-serif}canvas{display:block}
#ui{position:fixed;top:8px;left:8px}</style></head><body><div id=ui>drag to orbit</div>
<script src="https://cdnjs.cloudflare.com/ajax/libs/three.js/r128/three.min.js"></script>
<script>
const MODELS = __DATA__;
let W = innerWidth, H = innerHeight;
const renderer = new THREE.WebGLRenderer({antialias:true, preserveDrawingBuffer:true});
renderer.setSize(W,H); renderer.setPixelRatio(devicePixelRatio);
document.body.appendChild(renderer.domElement);
const scene = new THREE.Scene(); scene.background = new THREE.Color(0x2b2f36);
const cam = new THREE.PerspectiveCamera(30, W/H, 1, 1000);
const SH = {up:1, down:0.5, north:0.8, south:0.8, east:0.6, west:0.6};
function corners(f, a, b){
  const [x1,y1,z1]=a,[x2,y2,z2]=b;
  return {north:[[x2,y2,z1],[x1,y2,z1],[x2,y1,z1],[x1,y1,z1]],
    south:[[x1,y2,z2],[x2,y2,z2],[x1,y1,z2],[x2,y1,z2]],
    east:[[x2,y2,z2],[x2,y2,z1],[x2,y1,z2],[x2,y1,z1]],
    west:[[x1,y2,z1],[x1,y2,z2],[x1,y1,z1],[x1,y1,z2]],
    up:[[x1,y2,z1],[x2,y2,z1],[x1,y2,z2],[x2,y2,z2]],
    down:[[x1,y1,z2],[x2,y1,z2],[x1,y1,z1],[x2,y1,z1]]}[f];
}
function build(m){
  const tex = new THREE.TextureLoader().load(m.png);
  tex.magFilter = THREE.NearestFilter; tex.minFilter = THREE.NearestFilter;
  const mat = new THREE.MeshBasicMaterial({map:tex, vertexColors:true, transparent:true, alphaTest:0.1, side:THREE.DoubleSide});
  const root = new THREE.Group();
  for (const e of m.json.elements){
    const pos=[],uv=[],col=[],idx=[];
    let n=0;
    for (const f in e.faces){
      const c = corners(f, e.from, e.to), u = e.faces[f].uv.map(v=>v/16);
      const uvs=[[u[0],1-u[1]],[u[2],1-u[1]],[u[0],1-u[3]],[u[2],1-u[3]]];
      for (let i=0;i<4;i++){pos.push(...c[i]);uv.push(...uvs[i]);col.push(SH[f],SH[f],SH[f]);}
      idx.push(n,n+2,n+1,n+1,n+2,n+3); n+=4;
    }
    const g = new THREE.BufferGeometry();
    g.setAttribute('position', new THREE.Float32BufferAttribute(pos,3));
    g.setAttribute('uv', new THREE.Float32BufferAttribute(uv,2));
    g.setAttribute('color', new THREE.Float32BufferAttribute(col,3));
    g.setIndex(idx);
    const mesh = new THREE.Mesh(g, mat);
    if (e.rotation){
      const o = e.rotation.origin, a = e.rotation.angle*Math.PI/180;
      const piv = new THREE.Group(); piv.position.set(...o);
      mesh.position.set(-o[0],-o[1],-o[2]);
      piv.rotation[e.rotation.axis] = a; piv.add(mesh); root.add(piv);
    } else root.add(mesh);
  }
  return root;
}
const order = Object.keys(MODELS); const spacing = 34;
order.forEach((k,i)=>{ const g = build(MODELS[k]); const w = new THREE.Group(); g.position.set(-8,-8,-8); w.add(g);
  w.position.x = (i-(order.length-1)/2)*spacing; w.position.y = k==='thai_sanab'? 6 : 0; scene.add(w); });
let yaw = 0.5, pitch = 0.15, dist = 190;
const q = new URLSearchParams(location.search);
if (q.get('yaw')) yaw = +q.get('yaw'); if (q.get('pitch')) pitch=+q.get('pitch'); if (q.get('dist')) dist=+q.get('dist');
function draw(){ cam.position.set(Math.sin(yaw)*Math.cos(pitch)*dist, Math.sin(pitch)*dist+_ly, Math.cos(yaw)*Math.cos(pitch)*dist);
  cam.lookAt(0,_ly,0); renderer.render(scene,cam); }
let drag=null; addEventListener('mousedown',e=>drag=[e.clientX,e.clientY]); addEventListener('mouseup',()=>drag=null);
addEventListener('mousemove',e=>{ if(!drag) return; yaw-=(e.clientX-drag[0])*0.01; pitch+=(e.clientY-drag[1])*0.01; drag=[e.clientX,e.clientY]; });
addEventListener('wheel',e=>{dist*=e.deltaY>0?1.1:0.9;});
window._ly=8;
window.setView=(y,p,d,ly)=>{yaw=y;pitch=p;dist=d;if(ly!==undefined)_ly=ly;};
window.only=(i,y,p,d,ly)=>{scene.children.forEach((c,j)=>{c.visible=(i<0||j===i); if(i>=0)c.position.x=0; else c.position.x=(j-1.5)*spacing;}); setView(y,p,d,ly);};
addEventListener('resize',()=>{W=innerWidth;H=innerHeight;renderer.setSize(W,H);cam.aspect=W/H;cam.updateProjectionMatrix();});
if(q.get('only'))only(+q.get('only'),yaw,pitch,dist,+(q.get('ly')||8));
window.gui=(i,key)=>{ key=key||'gui';
  scene.children.forEach((c,j)=>{c.visible=(j===i); c.position.set(0,0,0); c.rotation.set(0,0,0); c.scale.set(1,1,1); c.matrixAutoUpdate=true;});
  const w=scene.children[i], d=MODELS[order[i]].json.display[key];
  const r=d.rotation.map(v=>v*Math.PI/180), s=d.scale, t=d.translation;
  const m=new THREE.Matrix4().makeTranslation(t[0],t[1],t[2])
   .multiply(new THREE.Matrix4().makeRotationX(r[0])).multiply(new THREE.Matrix4().makeRotationY(r[1])).multiply(new THREE.Matrix4().makeRotationZ(r[2]))
   .multiply(new THREE.Matrix4().makeScale(s[0],s[1],s[2]));
  w.matrixAutoUpdate=false; w.matrix.copy(m); w.position.y=0;
  window._gui=true; };
window.drawGui=()=>{ const oc=new THREE.OrthographicCamera(-8,8,8,-8,-100,100); oc.position.set(0,0,50); oc.lookAt(0,0,0);
  const sz=Math.min(W,H); renderer.setViewport(0,0,sz,sz); renderer.setScissorTest(false); renderer.render(scene,oc); };
(function loop(){ if(window._gui){drawGui();requestAnimationFrame(loop);return;}draw(); requestAnimationFrame(loop);})();
</script></body></html>"""
open(os.path.join(d, "preview.html"), "w", encoding="utf-8").write(html.replace("__DATA__", json.dumps(models)))
print("ok")
