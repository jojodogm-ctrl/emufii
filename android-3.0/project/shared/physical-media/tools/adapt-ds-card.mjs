/** Adapt stachiii_'s CC BY 4.0 card, preserving its 5,004 triangles, UVs and PBR detail.
 * node shared/physical-media/tools/adapt-ds-card.mjs
 * First preparation only: append --source <official downloaded GLB>.
 * See assets/models/ds-card-source.md. Uses an isolated headless browser, not user tabs.
 */
import {build} from 'esbuild';
import {chromium} from '@playwright/test';
import {mkdir,writeFile,readFile} from 'node:fs/promises';
import {createServer} from 'node:http';
import {fileURLToPath,pathToFileURL} from 'node:url';
import {createHash} from 'node:crypto';
import path from 'node:path';

const output=new URL('../assets/models/',import.meta.url);
const work=new URL('../test-output/ds-card-adapter/',import.meta.url);
const sha='abca13592080d1163de1f8afa29e869a93d3bcbc1a2225ecf47e2abdd639c18c';
const arg=process.argv.indexOf('--source');
const raw=arg>=0;
const source=raw?pathToFileURL(path.resolve(process.argv[arg+1])):new URL('stachiii-ds-prepared.source.glb',output);
const data=await readFile(source);
if(raw&&createHash('sha256').update(data).digest('hex')!==sha)throw new Error('Official DS source checksum differs from reviewed download.');
await mkdir(work,{recursive:true});
const entry=`
import * as T from 'three';
import {GLTFLoader} from 'three/addons/loaders/GLTFLoader.js';
import {GLTFExporter} from 'three/addons/exporters/GLTFExporter.js';
import asset from ${JSON.stringify(fileURLToPath(source).replaceAll('\\','/'))};
const provenance={author:'stachiii_',license:'CC-BY-4.0',source:'https://sketchfab.com/3d-models/2a768cba31054846817bcf2465611e21',officialSourceSha256:${JSON.stringify(sha)},originalTriangles:5004};
const parsed=await new GLTFLoader().parseAsync(Uint8Array.from(atob(asset.split(',')[1]),c=>c.charCodeAt(0)).buffer,'');
const selected=${raw ? "parsed.scene.getObjectByName('Cartouche_Ds').children[0]" : "parsed.scene.getObjectByName('author_card')"};
if(!selected?.isMesh||selected.geometry.index.count!==15012)throw new Error('Expected original 5,004-triangle card mesh.');
const geometry=selected.geometry.clone(),mat=selected.material.clone();
if(${raw}){
  const cache=new Map();
  for(const slot of ['map','normalMap','roughnessMap','metalnessMap','aoMap']){
    const texture=mat[slot];if(!texture)continue;
    if(!cache.has(texture.source)){
      const canvas=document.createElement('canvas');canvas.width=canvas.height=1024;
      const ctx=canvas.getContext('2d');ctx.drawImage(texture.image,0,0,1024,1024);
      if(slot==='map'){
        // Only the upper-left front-face atlas island contains Mario's print.
        // Replace that island with neutral plastic before adding the dynamic label.
        // All contact colours and rear shell wear remain original.
        ctx.fillStyle='#29282e';ctx.fillRect(0,0,Math.ceil(.515*1024),Math.ceil(.493*1024));
      }
      // The rear wordmark occupies the same atlas rectangle on every PBR map.
      const patch=ctx.getImageData(648,120,247,73);
      const {width,height,data}=patch;
      for(let x=1;x<width-1;x++){
        const edge=Math.min(1,x/5,(width-1-x)/5);
        for(let y=1;y<height-1;y++){
          const t=y/(height-1),pixel=(y*width+x)*4;
          for(let c=0;c<3;c++){
            const top=data[4*x+c],bottom=data[((height-1)*width+x)*4+c];
            data[pixel+c]+=(top*(1-t)+bottom*t-data[pixel+c])*edge;
          }
        }
      }
      ctx.putImageData(patch,648,120);
      cache.set(texture.source,canvas);
    }
    const t=texture.clone();t.image=cache.get(texture.source);t.needsUpdate=true;mat[slot]=t;
  }
}
const prepared=new T.Group();prepared.name='prepared_author_source';prepared.userData={...provenance,changes:'One of four identical cards retained; 4K maps resized to 1K; front print and rear wordmark removed; geometry, normals, tangents and UVs unchanged.'};
const authorCard=new T.Mesh(geometry.clone(),mat.clone());authorCard.name='author_card';prepared.add(authorCard);
const exporter=new GLTFExporter();
const preparedBytes=await exporter.parseAsync(prepared,{binary:true});
// The source is 33.687 x 35.091 x 1.758 mm. Normalize its coordinate axes and
// nominal external dimensions; preserve every indexed triangle and atlas UV.
geometry.rotateX(Math.PI/2);geometry.computeBoundingBox();
const center=geometry.boundingBox.getCenter(new T.Vector3()),size=geometry.boundingBox.getSize(new T.Vector3());
geometry.translate(-center.x,-center.y,-center.z);geometry.scale(.033/size.x,.035/size.y,.0038/size.z);
const root=new T.Group();root.name='media';
const shell=new T.Mesh(geometry,mat);shell.name='stachiii_original_shell_contacts';root.add(shell);
const p=new T.Shape();p.moveTo(-.01297,.01552);p.lineTo(.01297,.01552);p.quadraticCurveTo(.01372,.01552,.01372,.01477);
p.lineTo(.01372,-.01297);p.quadraticCurveTo(.01372,-.01372,.01297,-.01372);p.lineTo(-.01162,-.01372);
p.quadraticCurveTo(-.01212,-.01372,-.01247,-.01332);p.lineTo(-.01337,-.01237);p.quadraticCurveTo(-.01372,-.01202,-.01372,-.01152);
p.lineTo(-.01372,.01477);p.quadraticCurveTo(-.01372,.01552,-.01297,.01552);p.closePath();
const labelGeo=new T.ShapeGeometry(p,8),pos=labelGeo.getAttribute('position'),uv=labelGeo.getAttribute('uv');
for(let i=0;i<pos.count;i++)uv.setXY(i,(pos.getX(i)+.01372)/.02744,1-(pos.getY(i)+.01372)/.02924);
labelGeo.translate(0,0,.001912);
const label=new T.Mesh(labelGeo,new T.MeshStandardMaterial({color:0xeae9df,roughness:.62}));label.name='media_label';root.add(label);
root.userData={...provenance,provenance:'Adaptation of an existing CC BY card. Author geometry and UVs retained; rear wordmark removed from PBR maps.',
  model:'NTR-005',dimensionsMm:[33,35,3.8],contacts:17,upperRightLug:false,externalScrews:0,
  labelNode:'media_label',labelPlane:{center:[0,.0009,.001912],size:[.02744,.02924],normal:'+Z',clippedLowerLeft:true},
  triangles:5004+labelGeo.index.count/3,
  changes:'Single original card, axis/size normalization, 1024px embedded PBR maps, front print and rear wordmark removed, dynamic clipped label added.'};
const bytes=await exporter.parseAsync(root,{binary:true});
function encode(b){let s='';for(const v of new Uint8Array(b))s+=String.fromCharCode(v);return btoa(s);}
window.result={prepared:encode(preparedBytes),runtime:encode(bytes),triangles:root.userData.triangles};
`;
await writeFile(new URL('entry.js',work),entry);
await build({entryPoints:[fileURLToPath(new URL('entry.js',work))],bundle:true,format:'esm',loader:{'.glb':'dataurl'},outfile:fileURLToPath(new URL('bundle.js',work))});
await writeFile(new URL('index.html',work),'<script type="module" src="bundle.js"></script>');
const server=createServer(async(req,res)=>{try{const name=req.url==='/'?'index.html':req.url.slice(1);if(!['index.html','bundle.js'].includes(name))throw new Error('404');res.setHeader('Content-Type',name.endsWith('.js')?'text/javascript':'text/html');res.end(await readFile(new URL(name,work)));}catch{res.statusCode=404;res.end();}});
await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
const browser=await chromium.launch({channel:'msedge',headless:true});
try{
  const page=await browser.newPage();page.on('pageerror',error=>console.error(error.message));
  await page.goto('http://127.0.0.1:'+server.address().port);await page.waitForFunction(()=>window.result,{timeout:60000});
  const result=await page.evaluate(()=>window.result);
  if(raw)await writeFile(new URL('stachiii-ds-prepared.source.glb',output),Buffer.from(result.prepared,'base64'));
  const runtime=Buffer.from(result.runtime,'base64');await writeFile(new URL('ds-card.glb',output),runtime);
  console.log(JSON.stringify({file:'ds-card.glb',bytes:runtime.length,triangles:result.triangles,sha256:createHash('sha256').update(runtime).digest('hex')}));
}finally{await browser.close();await new Promise(resolve=>server.close(resolve));}
