package com.lenshub.platform

internal object LanSyncConsoleHtml {
    const val HTML: String = """
        <!doctype html>
        <html lang="en">
        <head>
        <meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
        <title>DarrenHub LAN Console</title>
        <style>
        body{font-family:system-ui,-apple-system,sans-serif;max-width:860px;margin:24px auto;padding:0 16px;background:#0f1411;color:#e7efe9}
        h1{margin:0 0 8px;color:#a8d5b5} .card{background:#18201b;border:1px solid #2b3830;border-radius:14px;padding:16px;margin:14px 0}
        input,button{padding:9px 12px;border-radius:10px;border:1px solid #3c4d42;background:#111713;color:#e7efe9}
        button{background:#3e5f47;border:none;cursor:pointer;font-weight:600} button:hover{background:#4d7557}
        table{width:100%;border-collapse:collapse;font-size:14px} td,th{padding:8px;border-bottom:1px solid #263129;text-align:left}
        #drop{border:2px dashed #4a6353;border-radius:12px;padding:24px;text-align:center;color:#9eb5a6}
        .row{display:flex;gap:8px;flex-wrap:wrap;align-items:center}
        pre{background:#111713;padding:10px;border-radius:8px;overflow:auto;max-height:220px;font-size:12px}
        </style></head><body>
        <h1>DarrenHub LAN Console</h1>
        <p style="color:#9eb5a6;margin-top:0">Zero-cloud TLS control panel on your local Wi-Fi (5-try PIN lockout)</p>
        <div class="card row">
          <input id="pin" placeholder="6-digit PIN" maxlength="6" autocomplete="off">
          <button onclick="loadAll()">Connect</button>
          <button onclick="triggerBackup()">Back Up Suite</button>
          <button onclick="pullBundle()">Download .lensbundle</button>
          <button onclick="pullCatalog()">Export Catalog</button>
        </div>
        <div class="card"><h3>Installed Suite</h3><table id="apps"><tr><th>App</th><th>Version</th><th>Status</th></tr></table></div>
        <div class="card"><h3>Push Local APK</h3><div id="drop">Drop an .apk here or choose file: <input type="file" id="apk" accept=".apk" onchange="pushApk(this.files[0])"></div><div id="pushMsg" style="margin-top:8px;color:#a8d5b5"></div></div>
        <div class="card"><h3>Upcoming Deadlines</h3><ul id="alerts" style="margin:0;padding-left:18px"></ul></div>
        <div class="card"><h3>Audit Log</h3><pre id="audit">-</pre></div>
        <script>
        const hdr=()=>({'X-DarrenHub-Pin':document.getElementById('pin').value.trim()});
        const esc=s=>String(s??'').replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
        async function loadAll(){
          const r=await fetch('/api/status',{headers:hdr()});
          if(!r.ok){alert('Invalid PIN or unauthorized');return;}
          const s=await r.json();
          const tbl=document.getElementById('apps');
          tbl.innerHTML='<tr><th>App</th><th>Version</th><th>Status</th></tr>'+s.apps.map(a=>'<tr><td>'+esc(a.name)+'</td><td>'+esc(a.versionName||'-')+'</td><td>'+(a.installed?'Installed':'Missing')+'</td></tr>').join('');
          const al=await (await fetch('/api/alerts',{headers:hdr()})).json();
          document.getElementById('alerts').innerHTML=al.length?al.map(x=>'<li><b>'+esc(x.title)+'</b> ('+esc(x.appId)+')</li>').join(''):'<li>No active alerts</li>';
          const au=await (await fetch('/api/audit',{headers:hdr()})).text();
          document.getElementById('audit').textContent=au;
        }
        async function triggerBackup(){
          const r=await fetch('/api/backup/trigger',{method:'POST',headers:hdr()});
          alert(r.ok?'Backup triggered: '+await r.text():'Failed');
        }
        async function pullBundle(){
          const r=await fetch('/api/vault/latest.lensbundle',{headers:hdr()});
          if(!r.ok){alert('No bundle available');return;}
          const b=await r.blob();const u=URL.createObjectURL(b);
          const a=document.createElement('a');a.href=u;a.download='latest.lensbundle';a.click();URL.revokeObjectURL(u);
        }
        async function pullCatalog(){
          const r=await fetch('/api/catalog',{headers:hdr()});
          if(!r.ok){alert('Failed');return;}
          const b=await r.blob();const u=URL.createObjectURL(b);
          const a=document.createElement('a');a.href=u;a.download='darrenhub-catalog.json';a.click();URL.revokeObjectURL(u);
        }
        async function pushApk(file){
          if(!file)return;
          const msg=document.getElementById('pushMsg');msg.textContent='Hashing & uploading '+file.name+'...';
          const buf=await file.arrayBuffer();
          const hash=Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256',buf))).map(b=>b.toString(16).padStart(2,'0')).join('');
          const r=await fetch('/api/apk/push?file='+encodeURIComponent(file.name),{method:'POST',headers:{...hdr(),'X-Sha256':hash,'Content-Type':'application/vnd.android.package-archive'},body:buf});
          msg.textContent=r.ok?'Uploaded: '+await r.text():'Error: '+await r.text();
        }
        const dz=document.getElementById('drop');
        dz.ondragover=e=>{e.preventDefault();};
        dz.ondrop=e=>{e.preventDefault();pushApk(e.dataTransfer.files[0]);};
        </script></body></html>
    """
}
