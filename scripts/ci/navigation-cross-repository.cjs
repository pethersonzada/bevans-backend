// Executado somente no runner isolado do backend. O harness simula React Native/GPS,
// mas o POST de Directions atravessa HTTP loopback, MockMvc, gateway e PostgreSQL reais.
const assert=require('node:assert/strict');
const fs=require('node:fs'),path=require('node:path');
const {harness,nodes,flush}=require(path.join(process.env.BEVANS_FRONTEND_DIR,'tests/helpers/mapa.cjs'));
const fixture=JSON.parse(fs.readFileSync(process.argv[2],'utf8'));
const url=process.argv[3];
assert.match(url,/^http:\/\/127\.0\.0\.1:\d+\/directions$/);
const dados=fixture.roteiro;
const pontoBase={latitude:-8.05,longitude:-35.05};
const cos=Math.cos(pontoBase.latitude*Math.PI/180),lonM=111195*cos,latM=111195;
const dx=(dados[1].longitude-pontoBase.longitude)*lonM,dy=(dados[1].latitude-pontoBase.latitude)*latM;
const len=Math.hypot(dx,dy),ex=dx/len,ey=dy/len,heading=(Math.atan2(ex,ey)*180/Math.PI+360)%360;
const ponto=(x,y)=>({longitude:pontoBase.longitude+(ex*x-ey*y)/lonM,latitude:pontoBase.latitude+(ey*x+ex*y)/latM});
(async()=>{
 const pedidos=[],respostas=[];let voo;
 const h=harness({dados,viagemId:fixture.viagemId,agoraInicial:fixture.agoraInicial,primeiraAmostra:false,statusCampos:{modalidade:'PRIVADA'},
   mapboxHandler:(_coords,n,_url,pedido)=>{
     pedidos.push({pedido,tempo:h.tempo()});
     voo=fetch(url,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(pedido)}).then(async r=>{
       const body=await r.json();respostas.push({estado:body.estado,codigo:body.codigo,origemUsada:body.origemUsada});
       return Response.json(body,{status:r.status,headers:r.headers});
     });return voo;
   }});
 const fix=async(x,y,a=45)=>{h.tick(ponto(x,y),{advance:1000,accuracy:a,speed:5,heading});await flush();if(voo){await voo;voo=null;await flush();}return nodes(h.render());};
 try{
   h.render();await flush();h.render();
   await fix(0,0,5);await fix(5,0,5);await fix(10,0,5);
   assert.equal(pedidos.length,1);assert.equal(respostas[0].estado,'VIARIA');
   const antes=h.gps().diagnosticosGps.filter(x=>x[0]==='episodio-restaurado').length;
   const perda=h.tempo()+1000;let restaurado=null,ultima=0;
   for(let t=1;t<=180;t++){
     const tela=await fix(10+t*5,40),controle=tela.find(x=>x.type==='Controls')?.props,manobra=tela.find(x=>x.type==='Maneuver')?.props.manobraAtual;
     const eventos=h.gps().diagnosticosGps.filter(x=>x[0]==='episodio-restaurado');
     if(pedidos.length>=4&&eventos.length>antes&&controle?.distanciaRestante>0&&controle.etaMinutos>0&&manobra){restaurado=h.tempo()-perda;ultima=t;break;}
   }
   assert.notEqual(restaurado,null,'sem restauração de orientação e indicadores');
   assert.deepEqual(respostas.map(x=>x.codigo),['Ok','Servidor','Ok','Ok']);
   assert.ok(respostas.filter(x=>x.estado==='VIARIA').every(x=>x.origemUsada==='CLIENTE'));
   assert.equal(new Set(pedidos.map(x=>x.pedido.requestId)).size,4);
   for(let t=ultima+1;t<=ultima+20;t++)await fix(10+t*5,40);
   assert.equal(pedidos.length,4,'não repetir consulta após recuperação');
   for(const p of pedidos){assert.equal(p.pedido.inicio,1);assert.equal(p.pedido.fim,dados.length-1);assert.equal(p.pedido.revisao,0);}
   assert.equal(h.gps().mutacoesOperacionais.length,0);
   console.log('NAV_CROSS_E2E '+JSON.stringify({restauradoMs:restaurado,primeiraTentativaMs:pedidos[1].tempo-perda,consultas:pedidos.length,manuais:0,codigos:respostas.map(x=>x.codigo)}));
 }finally{h.unmount();}
})().catch(e=>{console.error(e);process.exitCode=1;});
