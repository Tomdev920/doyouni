import re,sys
p='/downloads/src/web/index.html'
s=open(p,encoding='utf-8').read()
def rep(a,b,cnt=1):
    global s
    assert s.count(a)==cnt,(s.count(a),a[:70])
    s=s.replace(a,b)
# 1 nav
rep("justify-content:space-around;padding:10px 30px calc(12px + env(safe-area-inset-bottom));z-index:10}",
    "display:grid;grid-template-columns:1fr 76px 1fr;justify-items:center;padding:10px 20px calc(12px + env(safe-area-inset-bottom));z-index:10}")
rep("nav{position:fixed;bottom:0;left:50%;transform:translateX(-50%);width:100%;max-width:1080px;background:#fff;border-radius:26px 26px 0 0;box-shadow:0 -8px 30px rgba(26,31,63,.1);display:flex;align-items:center;",
    "nav{position:fixed;bottom:0;left:50%;transform:translateX(-50%);width:100%;max-width:1080px;background:#fff;border-radius:26px 26px 0 0;box-shadow:0 -8px 30px rgba(26,31,63,.1);align-items:center;")
rep("box-shadow:0 12px 24px rgba(255,93,108,.35);margin-top:-38px;transition:transform .16s var(--ease-spring)}",
    "box-shadow:0 0 0 6px #fff,0 8px 16px rgba(255,93,108,.18);margin-top:-44px;justify-self:center;transition:transform .16s var(--ease-spring)}")
# 2 header/stats
rep("header{background:linear-gradient(160deg,var(--navy),var(--navy2));color:#fff;padding:18px 18px 22px;","header{background:linear-gradient(160deg,var(--navy),var(--navy2));color:#fff;padding:18px 18px 52px;")
rep(".stats{display:grid;grid-template-columns:1fr 1fr;gap:12px;margin-top:-34px;",".stats{display:grid;grid-template-columns:1fr 1fr;gap:12px;margin-top:-32px;padding-top:2px;")
rep("header{padding:14px 12px 20px}","header{padding:14px 12px 44px}")
# 3 sheet css
rep("background:rgba(26,31,63,.45);backdrop-filter:blur(3px);","background:rgba(12,15,38,.72);backdrop-filter:blur(3px);")
rep("overflow-y:auto;overscroll-behavior:contain;-webkit-overflow-scrolling:touch;animation:sheetUp","overflow-y:auto;overflow-x:hidden;scrollbar-width:none;overscroll-behavior:contain;-webkit-overflow-scrolling:touch;animation:sheetUp")
css='''
.sheet::-webkit-scrollbar,.sbody::-webkit-scrollbar{display:none}
.sheet.fs{padding:0;display:flex;flex-direction:column;overflow:hidden;height:auto}
.shead{padding:8px 18px 4px;flex:none;touch-action:none}
.grab{width:44px;height:5px;border-radius:3px;background:#C5CAE0;margin:2px auto 10px}
.shrow{display:flex;align-items:center;justify-content:space-between;gap:10px}
.shrow h3{margin:0;font-size:18px}
.xbtn{width:38px;height:38px;border-radius:50%;border:none;background:#fff;color:var(--navy2);display:grid;place-items:center;cursor:pointer;box-shadow:0 2px 8px rgba(26,31,63,.08)}
.xbtn svg{width:18px;height:18px}
.sbody{flex:1;min-height:0;overflow-y:auto;overflow-x:hidden;scrollbar-width:none;overscroll-behavior:contain;padding:10px 18px 6px}
.sfoot{flex:none;display:flex;gap:10px;padding:12px 18px calc(14px + env(safe-area-inset-bottom));background:var(--bg);box-shadow:0 -6px 16px rgba(26,31,63,.07)}
.sfoot .btn{flex:1}.sfoot .btn.coral{flex:2}
.pwrap{position:relative}.pwrap input{padding-left:56px}
.pwrap .picbtn{position:absolute;left:6px;top:50%;transform:translateY(-50%);width:42px;height:42px;border-radius:12px;border:none;background:var(--lav);color:var(--navy2);display:grid;place-items:center;cursor:pointer}
.pwrap .picbtn svg{width:20px;height:20px;margin:0;vertical-align:0}
.moretog{width:100%;border:none;background:var(--lav);color:var(--navy2);font-family:inherit;font-size:14px;font-weight:800;padding:13px;border-radius:14px;display:flex;align-items:center;justify-content:center;gap:8px;cursor:pointer;margin-bottom:14px}
.moretog svg{width:16px;height:16px;transition:transform .2s}.moretog.on svg{transform:rotate(180deg)}
.dpick{position:relative;background:#fff;border-radius:14px;min-height:52px;display:flex;align-items:center;gap:10px;padding:0 14px;direction:rtl}
.dpick svg{width:20px;height:20px;color:var(--navy2);flex:none}
.dpick .dtxt{font-size:14px;font-weight:700;color:var(--ink)}.dpick .dtxt.ph{color:var(--muted);font-weight:600}
.dpick input{position:absolute;inset:0;width:100%;height:100%;opacity:0;cursor:pointer;border:0;padding:0;font-size:16px}
.remline{display:flex;align-items:center;justify-content:space-between;gap:10px;background:#FFF2CC;border-radius:12px;padding:10px 14px;font-size:13px;font-weight:800;color:#8A6200;margin-bottom:14px}
.linkbtn{border:none;background:none;font-family:inherit;font-size:13px;font-weight:900;color:var(--coral-d);text-decoration:underline;cursor:pointer;padding:4px}
'''
rep("/* ---------- detail ---------- */",css+"\n/* ---------- detail ---------- */")
# HTML sheet
i=s.index('<div class="overlay" id="debtOverlay">'); j=s.index('<!-- payment sheet -->')
old=s[i:j]
def grab(a,b):
    x=old.index(a); y=old.index(b,x); return old[x:y]
seg_old=grab('<div class="field"><label>نوع الدين</label>','<div class="field"><label>اسم الشخص</label>')
seg_new=seg_old.replace('''        <button id="segToMe" class="toMe on">فلوس لي (أنا الدائن)</button>
        <button id="segOnMe" class="onMe">فلوس عليّ (أنا المدين)</button>''','''        <button id="segOnMe" class="onMe">فلوس عليّ (أنا المدين)</button>
        <button id="segToMe" class="toMe on">فلوس لي (أنا الدائن)</button>''')
assert seg_new!=seg_old
person=grab('<div class="field"><label>اسم الشخص</label>','<div class="field"><label>نوع الشخص')
cat=grab('<div class="field"><label>نوع الشخص','<div class="field"><label>رقم التليفون')
phone='''<div class="field"><label>رقم التليفون (اختياري)</label><div class="pwrap"><input id="fPhone" type="tel" inputmode="tel" autocomplete="off" placeholder="مثال: 01012345678" dir="ltr" style="text-align:right"><button type="button" class="picbtn" id="pickContact" aria-label="اختار من جهات الاتصال" title="اختار من جهات الاتصال"></button></div></div>
'''
amount=grab('<div class="field"><label>المبلغ (ج.م)</label>','<div class="frow">')
CAL='<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><rect x="3" y="4.5" width="18" height="17" rx="3"/><path d="M3 10h18M8 2.5v4M16 2.5v4"/></svg>'
def dp(lbl,idd): return f'<div class="field"><label>{lbl}</label><div class="dpick" id="{idd}W">{CAL}<span class="dtxt" id="{idd}T"></span><input id="{idd}" type="date"></div></div>'
dates='<div class="frow">'+dp('تاريخ التسجيل','fCreated')+dp('موعد السداد (اختياري)','fDue')+'</div>\n'
note=grab('<button type="button" class="btn ghost" id="addNoteBtn"','<div class="field"><label>الأولوية</label>')
prio=grab('<div class="field"><label>الأولوية</label>','<div class="switchrow">')
sw=grab('<div class="switchrow">','<div class="note-strip"')
rem='''<div class="remline" id="remDefBox"><span id="remDefTxt">تذكير تلقائي: مفعّل</span><button type="button" class="linkbtn" id="remCustomBtn">تعديل</button></div>
    '''
cfg=grab('<div class="remcfg" id="remCfg">','<div class="btnrow">')
XSVG='<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.6" stroke-linecap="round"><path d="M6 6l12 12M18 6 6 18"/></svg>'
CH='<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round"><path d="M6 9l6 6 6-6"/></svg>'
new=f'''<div class="overlay" id="debtOverlay">
  <div class="sheet fs">
    <div class="shead" id="debtHead"><div class="grab"></div><div class="shrow"><h3 id="debtFormTitle">إضافة دين جديد</h3><button class="xbtn" id="debtClose" type="button" aria-label="إغلاق">{XSVG}</button></div></div>
    <div class="sbody">
    {seg_new}{cat}{person}{phone}    {amount}    <button type="button" class="moretog" id="moreToggle"><span>خيارات إضافية</span>{CH}</button>
    <div id="moreBox" class="hidden">
    {dates}    {note}    {prio}    {sw}    {rem}{cfg}    </div>
    </div>
    <div class="sfoot"><button class="btn ghost" id="debtCancel" type="button">إلغاء</button><button class="btn coral" id="debtSave" type="button">حفظ</button></div>
  </div>
</div>

'''
# order: type, person type(cat) first then name? user: type, name, person type, phone, amount
new=new.replace(seg_new+cat+person,seg_new+person+cat)
s=s[:i]+new+s[j:]
# JS
rep("$('debtSaveTop').onclick=()=>$('debtSave').click();\n","""$('debtClose').onclick=()=>$('debtOverlay').classList.remove('on');
$('moreToggle').onclick=()=>setMore(!$('moreToggle').classList.contains('on'));
function setMore(o){$('moreToggle').classList.toggle('on',o);$('moreBox').classList.toggle('hidden',!o);}
function dtxt(id){const v=$(id).value,t=$(id+'T');if(!v){t.textContent='اختار التاريخ';t.classList.add('ph');return;}t.classList.remove('ph');const [y,m,d]=v.split('-').map(Number);try{t.textContent=new Date(y,m-1,d).toLocaleDateString('ar-EG',{day:'numeric',month:'long',year:'numeric'});}catch(e){t.textContent=v;}}
function syncDates(){dtxt('fCreated');dtxt('fDue');}
['fCreated','fDue'].forEach(id=>{$(id).addEventListener('input',()=>dtxt(id));$(id).addEventListener('change',()=>dtxt(id));$(id).addEventListener('click',()=>{try{$(id).showPicker&&$(id).showPicker();}catch(e){}});});
{let y0=null;const h=$('debtHead');h.addEventListener('touchstart',e=>{y0=e.touches[0].clientY;},{passive:true});h.addEventListener('touchend',e=>{if(y0!==null&&e.changedTouches[0].clientY-y0>70)$('debtOverlay').classList.remove('on');y0=null;});}
""")
rep("  syncSeg();syncPrio();syncBefore();\n  $('debtOverlay').classList.add('on');","  syncSeg();syncPrio();syncBefore();syncDates();\n  setMore(!!(d&&(d.dueDate||(d.notes||'').trim()||prioOf(d)>0)));\n  $('debtOverlay').classList.add('on');\n  $('debtOverlay').querySelector('.sbody').scrollTop=0;")
rep("$('pickContact').innerHTML=ICO_USER+'اختار من جهات الاتصال';","$('pickContact').innerHTML=ICO_USER;")
# reminder text
n=len(re.findall(r"\$\('remDefTxt'\)\.textContent=\(same\?.*?remSummary\(.*?\}\}\);\}\}",s))
s,k=re.subn(r"\$\('remDefTxt'\)\.textContent=\(same\?.*?remSummary\(.*?\}\}\);\}\}",lambda m:"$('remDefTxt').textContent=same?'تذكير تلقائي: مفعّل':'تذكير مخصص: مفعّل';}}",s)
assert k==1,k
open(p,'w',encoding='utf-8').write(s)
