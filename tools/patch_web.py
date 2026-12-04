#!/usr/bin/env python3
"""Turn the deployed web HTML into the Android asset: swap emojis for SVG icons,
route storage/notifications/backup through the native bridge (window.Android)."""
import re,sys
src,dst=sys.argv[1],sys.argv[2]
s=open(src,encoding='utf8').read()
def rep(old,new,count=1):
    global s
    n=s.count(old)
    if n<1: sys.exit('MISSING: '+old[:70])
    if count and n!=count: sys.exit('COUNT %d != %d: %s'%(n,count,old[:70]))
    s=s.replace(old,new)
P=lambda d,w=2.2:'<svg class="ico" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="%s" stroke-linecap="round" stroke-linejoin="round">%s</svg>'%(w,d)
I={
 'fire':P('<path d="M12 22c4.4 0 7-2.8 7-6.5 0-2.6-1.3-4.4-2.6-5.9-.4 1.2-1 2-2 2.4.5-3.6-.9-7.2-4.6-10-.2 3.2-1.8 5-3.4 6.9C4.9 10.5 5 13 5 15.5 5 19.2 7.6 22 12 22z"/>'),
 'star':P('<path d="m12 2.8 2.8 5.8 6.3.9-4.6 4.4 1.1 6.3L12 17.2l-5.6 3 1.1-6.3L2.9 9.5l6.3-.9z"/>'),
 'check':P('<path d="m5 12.5 4.5 4.5L19 7.5"/>',2.8),
 'alert':P('<path d="M10.3 3.9 1.8 18a2 2 0 0 0 1.7 3h17a2 2 0 0 0 1.7-3L13.7 3.9a2 2 0 0 0-3.4 0z"/><path d="M12 9v4M12 17h.01"/>'),
 'clock':P('<circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 3"/>'),
 'cal':P('<rect x="3" y="4" width="18" height="18" rx="3"/><path d="M16 2v4M8 2v4M3 10h18"/>'),
 'hand':P('<path d="m11 17 2 2a1.4 1.4 0 0 0 2-2"/><path d="m14 14 2.5 2.5a1.4 1.4 0 0 0 2-2l-3.9-3.9"/><path d="M8 12 5 9"/><path d="m3 11 4-4 4 1 3-2 6 5-2.5 2.5"/>'),
 'search':P('<circle cx="11" cy="11" r="7"/><path d="m21 21-4.3-4.3"/>'),
 'party':P('<path d="m4 20 4.5-12 7.5 7.5z"/><path d="M14 5v.01M19 9v.01M17 3v.01M20 14v.01"/>'),
 'note':P('<path d="M14 3H6a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V9z"/><path d="M14 3v6h6M8 13h8M8 17h6"/>'),
 'plus':P('<path d="M12 5v14M5 12h14"/>',2.6),
 'minus':P('<path d="M5 12h14"/>',2.6),
 'bell':P('<path d="M18 8A6 6 0 0 0 6 8c0 7-3 9-3 9h18s-3-2-3-9"/><path d="M13.73 21a2 2 0 0 1-3.46 0"/>'),
 'bellok':P('<path d="M18 8A6 6 0 0 0 6 8c0 7-3 9-3 9h18s-3-2-3-9"/><path d="M13.73 21a2 2 0 0 1-3.46 0"/><path d="m9 10 2 2 4-4" stroke-width="2"/>'),
 'x':P('<path d="M6 6l12 12M18 6 6 18"/>',2.6),
 'relax':P('<circle cx="12" cy="12" r="9"/><path d="M8 14s1.5 2 4 2 4-2 4-2M9 9h.01M15 9h.01"/>'),
}
# CSS for icons
rep('/* ---------- header ---------- */','.ico{width:1.1em;height:1.1em;vertical-align:-.17em;flex-shrink:0}\n.chip .ico{width:13px;height:13px;vertical-align:middle}\n.btn .ico{width:17px;height:17px;vertical-align:-3px;margin-inline-end:5px}\n.empty .em{display:flex;justify-content:center}.empty .em .ico{width:44px;height:44px;color:var(--muted)}\n.rem-item .ric .ico{width:19px;height:19px}\n.sec-h h2 .ico{width:17px;height:17px;vertical-align:-3px;margin-inline-end:5px}\n.dhero .rem .ico,.meta .ico{width:14px;height:14px;vertical-align:-2px}\n.seg button .ico{width:14px;height:14px;vertical-align:-2px;margin-inline-start:3px}\n.note-strip .ico{width:15px;height:15px;vertical-align:-3px;margin-inline-end:5px}\n/* ---------- header ---------- */')
# JS icon table
rep("'use strict';\n","'use strict';\nconst ICO="+repr(I).replace("\\'","'")+";\nconst IS_ANDROID=typeof window.Android!=='undefined';\n")
# chips
rep('''<span class="chip done">مسدد ✓</span>''','''<span class="chip done">'+ICO.check+' مسدد</span>''')
rep('''`<span class="chip vlate">🚨 متأخر جدًا''','''`<span class="chip vlate">${ICO.alert} متأخر جدًا''')
rep('''<span class="chip prio-h">🔥 أولوية عالية</span>''','''<span class="chip prio-h">'+ICO.fire+' أولوية عالية</span>''')
rep('''<span class="chip prio-m">⭐ مهمة</span>''','''<span class="chip prio-m">'+ICO.star+' مهمة</span>''')
# static HTML
rep('عالية 🔥</button>','عالية <svg class="ico" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><path d="M12 22c4.4 0 7-2.8 7-6.5 0-2.6-1.3-4.4-2.6-5.9-.4 1.2-1 2-2 2.4.5-3.6-.9-7.2-4.6-10-.2 3.2-1.8 5-3.4 6.9C4.9 10.5 5 13 5 15.5 5 19.2 7.6 22 12 22z"/></svg></button>')
# home
rep('<h2>🚨 الديون المتأخرة جدًا (${vlate.length})</h2>','<h2>${ICO.alert}الديون المتأخرة جدًا (${vlate.length})</h2>')
rep('<h2>⏰ متأخر — محتاج متابعة</h2>','<h2>${ICO.clock}متأخر — محتاج متابعة</h2>')
rep('<h2>📅 يقترب موعد سدادها</h2>','<h2>${ICO.cal}يقترب موعد سدادها</h2>')
rep('<div class="em">🤝</div>','<div class="em">${ICO.hand}</div>')
rep('<div class="em">🔍</div>','<div class="em">${ICO.search}</div>')
# detail
rep("isSettled(d)?'اتسدد بالكامل 🎉':","isSettled(d)?ICO.party+' اتسدد بالكامل':")
rep("['عادية','مهمة ⭐','عالية 🔥'][prioOf(d)]","['عادية','مهمة','عالية'][prioOf(d)]")
rep("التذكير: ${d.remind?'مفعّل 🔔 — '+remSummary(d):'مقفول'}","التذكير: ${d.remind?'مفعّل — '+remSummary(d):'مقفول'}")
# ics button -> removed on android (native reminders)
i=s.index("${d.remind&&d.dueDate&&!isSettled(d)?`<button class=\"btn ghost sm\"")
j=s.index("`:''}",i)+5
s=s[:i]+"${(!IS_ANDROID&&d.remind&&d.dueDate&&!isSettled(d))?`<button class=\"btn ghost sm\" style=\"margin-bottom:14px\" onclick=\"exportIcs()\">${ICO.cal} ضيف التذكيرات لتقويم الموبايل (تنبيه حقيقي)</button>`:''}"+s[j:]
rep("${d.notes?`<div class=\"note-strip\" style=\"background:var(--lav);color:var(--navy2)\">📝 ${esc(d.notes)}</div>`:''}","${d.notes?`<div class=\"note-strip\" style=\"background:var(--lav);color:var(--navy2)\">${ICO.note}${esc(d.notes)}</div>`:''}")
rep('<button class="btn green" onclick="openInc()">➕ زيادة المبلغ</button>','<button class="btn green" onclick="openInc()">${ICO.plus}زيادة المبلغ</button>')
rep('<button class="btn coral" onclick="openPay()">➖ سداد / تنقيص</button>','<button class="btn coral" onclick="openPay()">${ICO.minus}سداد / تنقيص</button>')
rep('''onclick="delInc('${p.id}')">✕</button>''','''onclick="delInc('${p.id}')">${ICO.x}</button>''')
n=s.count('✕</button>')
s=s.replace('✕</button>','${ICO.x}</button>')
# bell panel
rep('background:var(--coral);color:#fff">🚨</div>','background:var(--coral);color:#fff">${ICO.alert}</div>')
rep('color:var(--coral-d)">⏰</div>','color:var(--coral-d)">${ICO.clock}</div>')
rep('color:#B97A0A">📅</div>','color:#B97A0A">${ICO.cal}</div>')
rep('color:var(--navy)">🔔</div>','color:var(--navy)">${ICO.bell}</div>')
rep('<div class="em">😌</div>','<div class="em">${ICO.relax}</div>')
# toasts & text
for a,b in [("اتسدد الدين بالكامل 🎉","اتسدد الدين بالكامل"),("'تم التعديل ✓'","'تم التعديل'"),("'اتسجل الدين ✓'","'اتسجل الدين'"),("'اتسجل السداد ✓'","'اتسجل السداد'"),("'اتزوّد المبلغ ✓'","'اتزوّد المبلغ'"),("'اتحفظ ✓'","'اتحفظ'"),("'اتصدّرت نسخة احتياطية ✓'","'اتصدّرت نسخة احتياطية'"),("'اتستوردت البيانات ✓'","'اتستوردت البيانات'"),("'افتح الملف عشان يضاف للتقويم ✓'","'افتح الملف عشان يضاف للتقويم'")]:
    s=s.replace(a,b)
s=s.replace("'اتسدد الدين بالكامل 🎉'","'اتسدد الدين بالكامل'")
s=s.replace("${r.kind==='vlate'?' 🚨':''}","${r.kind==='vlate'?' (متأخر جدًا)':''}")
# notification state text
rep("function notifSupported(){return ('Notification' in window);}","function notifPerm(){if(IS_ANDROID)return window.Android.notifPermission();return ('Notification' in window)?Notification.permission:'unsupported';}\nfunction notifSupported(){return IS_ANDROID||('Notification' in window);}")
i=s.index("function notifStateText(){"); j=s.index("$('bellBtn').onclick")
s=s[:i]+'''function notifStateText(){
  const p=notifPerm();
  if(IS_ANDROID){
    if(p==='granted')return 'إشعارات التذكير شغّالة. هتوصلك تنبيهات المتأخر والمستحق حتى والتطبيق مقفول.';
    if(p==='denied')return 'إذن الإشعارات مقفول. فعّله من إعدادات الأندرويد عشان توصلك التذكيرات والتطبيق مقفول.';
    return 'فعّل إذن الإشعارات عشان توصلك تنبيهات السداد والتطبيق مقفول.';
  }
  if(!notifSupported())return 'المتصفح ده مش بيدعم إشعارات النظام. التذكيرات هتظهر هنا جوه التطبيق.';
  if(p==='granted')return 'إشعارات النظام مفعّلة، هنوّهك بالمتأخر والمستحق النهارده وانت فاتح التطبيق.';
  if(p==='denied')return 'إشعارات النظام مترفوضة من إعدادات المتصفح. التذكيرات هتفضل ظاهرة هنا.';
  return 'فعّل إشعارات النظام عشان يوصلك تنبيه بالمتأخر والمستحق وانت فاتح التطبيق.';
}
'''+s[j:]
rep("if(notifSupported()&&Notification.permission==='default'){","if(notifSupported()&&notifPerm()!=='granted'&&!(IS_ANDROID&&notifPerm()==='denied'&&false)){")
rep("function askNotif(){Notification.requestPermission().then(()=>{$('notifState').textContent=notifStateText();fireNotifs(true);});}","function askNotif(){if(IS_ANDROID){window.Android.requestNotifPermission();return;}Notification.requestPermission().then(()=>{$('notifState').textContent=notifStateText();fireNotifs(true);});}\nwindow.onNotifPermission=function(){const e=$('notifState');if(e)e.textContent=notifStateText();};")
rep("function fireNotifs(force){\n  if(","function fireNotifs(force){\n  if(IS_ANDROID)return;\n  if(")
rep("تفعيل إشعارات النظام</button>`;","${notifPerm()==='denied'&&IS_ANDROID?'فتح إعدادات الإشعارات':'تفعيل إشعارات النظام'}</button>`;")
# storage
rep("function load(){try{const raw=localStorage.getItem(LS_KEY);","function load(){try{let raw=null;if(IS_ANDROID){raw=window.Android.loadState()||null;}if(!raw)raw=localStorage.getItem(LS_KEY);")
rep("function save(){localStorage.setItem(LS_KEY,JSON.stringify(state));}","function save(){const j=JSON.stringify(state);try{localStorage.setItem(LS_KEY,j);}catch(e){}if(IS_ANDROID)window.Android.saveState(j);}")
# export
rep("const blob=new Blob([JSON.stringify(state,null,2)],{type:'application/json'});\n  const a=document.createElement('a');a.href=URL.createObjectURL(blob);a.download='doyouni-backup-'+todayStr()+'.json';a.click();",
"const name='doyouni-backup-'+todayStr()+'.json';\n  if(IS_ANDROID){window.Android.exportBackup(JSON.stringify(state,null,2),name);return;}\n  const blob=new Blob([JSON.stringify(state,null,2)],{type:'application/json'});\n  const a=document.createElement('a');a.href=URL.createObjectURL(blob);a.download=name;a.click();")
# settings note
rep("بياناتك متخزنة محليًا على جهازك بس. خد نسخة احتياطية كل فترة، وتقدر ترجعها على أي جهاز — وكمان هنقدر ننقلها لتطبيق الأندرويد بعدين.","بياناتك متخزنة محليًا على جهازك بس. خد نسخة احتياطية كل فترة، وتقدر ترجعها على أي جهاز، وهي نفس ملف النسخة بتاع تطبيق الأندرويد ونسخة الويب.")
# back button hook + overlays + init
rep("/* ================= init ================= */\nload();renderHome();","""/* ================= android hooks ================= */
window.androidBack=function(){
  const o=[...document.querySelectorAll('.overlay.on')];
  if(o.length){o.forEach(x=>x.classList.remove('on'));return true;}
  if(curTab==='detail'){show('list');return true;}
  if(curTab==='list'){show('home');return true;}
  return false;
};
window.androidOpenDebt=function(id,pay){
  if(!state.debts.find(x=>x.id===id))return;
  document.querySelectorAll('.overlay.on').forEach(x=>x.classList.remove('on'));
  openDetail(id);
  if(pay){const d=state.debts.find(x=>x.id===id);if(d&&!isSettled(d))openPay();}
};
window.androidReload=function(){load();renderHome();if(curTab==='list')renderList();if(curTab==='detail')renderDetail();};
/* ================= init ================= */
load();renderHome();
if(IS_ANDROID)window.Android.saveState(JSON.stringify(state));
""")
# import: sync after import is done by save(). android file chooser handles input[type=file]
exec(open(__import__('os').path.join(__import__('os').path.dirname(__import__('os').path.abspath(__file__)),'patch_phone.py'),encoding='utf8').read())
# leftover emoji check
bad=[c for c in set(s) if ord(c)>0x2000 and not (0x2000<=ord(c)<=0x206F) and not (0xFB50<=ord(c)<=0xFEFC) and ord(c)!=0x20AC]
bad=[c for c in bad if not (0x600<=ord(c)<=0x6FF)]
# font data is ascii; report any left
print('leftover symbols:',[(c,hex(ord(c))) for c in bad])
open(dst,'w',encoding='utf8').write(s)
