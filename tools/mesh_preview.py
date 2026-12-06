"""Build a three.js preview page for the OBJ weapons: python -I tools/mesh_preview.py build/weapons_mesh name1 name2 ...
Open preview.html via a local http server; ?yaw=&pitch=&dist=&ly= control the camera, ?only=<i> shows one model."""
import base64
import json
import os
import sys

d = sys.argv[1]
names = sys.argv[2:]
models = {}
for n in names:
    models[n] = {"obj": open(os.path.join(d, n + ".obj"), encoding="utf-8").read(),
                 "png": "data:image/png;base64," + base64.b64encode(open(os.path.join(d, n + ".png"), "rb").read()).decode()}
html = """<!doctype html><meta charset=utf-8><title>Kla mesh preview</title>
<style>body{margin:0;background:#2b2f36;overflow:hidden}</style><body>
<script src="https://cdnjs.cloudflare.com/ajax/libs/three.js/r128/three.min.js"></script><script>
const MODELS = __DATA__;
const W = innerWidth, H = innerHeight;
const renderer = new THREE.WebGLRenderer({antialias:true, preserveDrawingBuffer:true});
renderer.setSize(W,H); document.body.appendChild(renderer.domElement);
const scene = new THREE.Scene(); scene.background = new THREE.Color(0x2b2f36);
const cam = new THREE.PerspectiveCamera(28, W/H, 0.1, 1000);
scene.add(new THREE.AmbientLight(0xffffff, 0.55));
const dl = new THREE.DirectionalLight(0xffffff, 0.75); dl.position.set(-1,1.2,1.5); scene.add(dl);
function parse(m){
  const v=[],vt=[],vn=[],groups={};let mat='kla_solid';
  for (const ln of m.obj.split('\\n')){
    const t=ln.trim().split(/\\s+/);
    if(t[0]==='v')v.push(t.slice(1).map(Number)); else if(t[0]==='vt')vt.push(t.slice(1).map(Number));
    else if(t[0]==='vn')vn.push(t.slice(1).map(Number)); else if(t[0]==='usemtl')mat=t[1];
    else if(t[0]==='f'){ const g=groups[mat]||(groups[mat]={p:[],u:[],n:[]});
      const vs=t.slice(1);
      for(let k=1;k<vs.length-1;k++) for(const q of [vs[0],vs[k],vs[k+1]]){const [a,b,c]=q.split('/').map(Number);
        g.p.push(...v[a-1].map(x=>x*16)); g.u.push(vt[b-1][0],vt[b-1][1]); g.n.push(...vn[c-1]);}}
  }
  const tex=new THREE.TextureLoader().load(m.png); tex.magFilter=THREE.NearestFilter; tex.minFilter=THREE.NearestFilter;
  const grp=new THREE.Group();
  for(const k in groups){const g=groups[k], geo=new THREE.BufferGeometry();
    geo.setAttribute('position',new THREE.Float32BufferAttribute(g.p,3));
    geo.setAttribute('uv',new THREE.Float32BufferAttribute(g.u,2));
    geo.setAttribute('normal',new THREE.Float32BufferAttribute(g.n,3));
    const mt = k==='kla_glow' ? new THREE.MeshBasicMaterial({map:tex,alphaTest:0.5,side:THREE.DoubleSide})
             : new THREE.MeshLambertMaterial({map:tex,alphaTest:0.5,side:k==='kla_cloth'?THREE.DoubleSide:THREE.FrontSide});
    grp.add(new THREE.Mesh(geo,mt));}
  return grp;
}
const names=Object.keys(MODELS), roots=[];
names.forEach((n,i)=>{const g=parse(MODELS[n]); g.position.set(-8+(i-(names.length-1)/2)*30,0,-8); scene.add(g); roots.push(g);});
const q=new URLSearchParams(location.search);
let yaw=+(q.get('yaw')||0.5), pitch=+(q.get('pitch')||0.12), dist=+(q.get('dist')||110), ly=+(q.get('ly')||8);
if(q.get('only')!==null){const o=+q.get('only'); roots.forEach((g,i)=>{g.visible=i===o; g.position.set(-8,0,-8);});}
function draw(){cam.position.set(Math.sin(yaw)*Math.cos(pitch)*dist, ly+Math.sin(pitch)*dist, Math.cos(yaw)*Math.cos(pitch)*dist);
  cam.lookAt(0,ly,0); renderer.render(scene,cam); requestAnimationFrame(draw);} draw();
let drag=null; addEventListener('mousedown',e=>drag=[e.clientX,e.clientY]); addEventListener('mouseup',()=>drag=null);
addEventListener('mousemove',e=>{if(!drag)return;yaw-=(e.clientX-drag[0])*0.01;pitch+=(e.clientY-drag[1])*0.01;drag=[e.clientX,e.clientY];});
addEventListener('wheel',e=>{dist*=e.deltaY>0?1.1:0.9;});
</script>"""
open(os.path.join(d, "preview.html"), "w", encoding="utf-8").write(html.replace("__DATA__", json.dumps(models)))
print("ok")
