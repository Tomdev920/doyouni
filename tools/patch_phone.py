# executed inside patch_web.py (uses rep, P, s). Adds optional phone number + contact sheet (call / WhatsApp).
rep('<div class="field"><label>اسم الشخص</label><input id="fPerson" placeholder="مثال: أحمد محمود"></div>','<div class="field"><label>اسم الشخص</label><input id="fPerson" placeholder="مثال: أحمد محمود"></div>\n    <div class="field"><label>رقم التليفون (اختياري)</label><input id="fPhone" type="tel" inputmode="tel" autocomplete="off" placeholder="مثال: 01012345678" dir="ltr" style="text-align:right"></div>')
rep("$('fPerson').value=d?d.person:'';","$('fPerson').value=d?d.person:'';\n  $('fPhone').value=d?(d.phone||''):'';")
rep("Object.assign(d,{person,amount,","Object.assign(d,{phone:($('fPhone').value.trim()||undefined),person,amount,")
rep("state.debts.push({id:uid(),person,amount,","state.debts.push({id:uid(),phone:($('fPhone').value.trim()||undefined),person,amount,")
PH=P('<path d="M22 16.9v3a2 2 0 0 1-2.2 2 19.8 19.8 0 0 1-8.6-3.1 19.5 19.5 0 0 1-6-6A19.8 19.8 0 0 1 2.1 4.2 2 2 0 0 1 4.1 2h3a2 2 0 0 1 2 1.7c.1.9.4 1.8.7 2.7a2 2 0 0 1-.5 2.1L8.1 9.8a16 16 0 0 0 6 6l1.3-1.2a2 2 0 0 1 2.1-.4c.9.3 1.8.6 2.7.7a2 2 0 0 1 1.7 2z"/>')
WA=P('<path d="M21 11.5a8.4 8.4 0 0 1-12.4 7.4L3 20.5l1.7-5.4A8.4 8.4 0 1 1 21 11.5z"/><path d="M9 8.5c0 3.5 3 6.5 6.5 6.5l1-1.5-2-1-1 .8a4 4 0 0 1-1.8-1.8l.8-1-1-2z" stroke-width="1.6"/>')
rep("const IS_ANDROID=","const ICO_PHONE=%r,ICO_WA=%r;\nconst IS_ANDROID="%(PH,WA))
rep('<div class="acts">','${d.phone?`<button class="btn navy sm" style="margin-bottom:12px" onclick="openContact()">${ICO_PHONE}تواصل مع ${esc(d.person)}</button>`:\'\'}\n    <div class="acts">')
rep('<div id="toast"></div>','''<!-- contact sheet -->
<div class="overlay" id="contactOverlay">
  <div class="sheet">
    <h3>تواصل</h3>
    <div class="note-strip" id="contactHint"></div>
    <div class="btnrow" style="margin-bottom:10px"><button class="btn navy" id="contactCall"></button></div>
    <div class="btnrow" style="margin-bottom:10px"><button class="btn green" id="contactWa"></button></div>
    <div class="btnrow"><button class="btn ghost" id="contactCancel">إلغاء</button></div>
  </div>
</div>

<div id="toast"></div>''')
rep("/* ================= confirm ================= */","""/* ================= contact ================= */
function phoneDigits(p){let x=String(p||'').replace(/[^\\d+]/g,'');if(x.startsWith('+'))return x.slice(1).replace(/\\D/g,'');x=x.replace(/\\D/g,'');if(x.startsWith('00'))return x.slice(2);if(x.startsWith('0'))return '20'+x.slice(1);return x;}
function openLink(u){if(IS_ANDROID)window.Android.openUrl(u);else if(u.startsWith('tel:'))location.href=u;else window.open(u,'_blank','noopener');}
function openContact(){
  const d=state.debts.find(x=>x.id===curDetail);if(!d||!d.phone)return;
  const dg=phoneDigits(d.phone);
  if(dg.length<7||dg.length>15)return toast('رقم التليفون مش صالح');
  $('contactHint').textContent=d.person+' — '+d.phone;
  $('contactCall').innerHTML=ICO_PHONE+'مكالمة تليفون';
  $('contactWa').innerHTML=ICO_WA+'محادثة واتساب';
  $('contactCall').onclick=()=>{$('contactOverlay').classList.remove('on');openLink('tel:+'+dg);};
  $('contactWa').onclick=()=>{$('contactOverlay').classList.remove('on');openLink('https://wa.me/'+dg);};
  $('contactOverlay').classList.add('on');
}
window.openContact=openContact;
$('contactCancel').onclick=()=>$('contactOverlay').classList.remove('on');

/* ================= confirm ================= */""")

# ---- payment sheet: one amount input, button "سداد", cancel kept ----
rep('    <div class="note-strip" id="payHint"></div>\n','')
rep('    <div class="field"><label>التاريخ</label><input id="pDate" type="date"></div>\n    <div class="field"><label>ملاحظة</label><input id="pNote" placeholder="اختياري"></div>\n    <div class="btnrow" style="margin-bottom:10px"><button class="btn ghost" id="payFull">سداد كامل المتبقي</button></div>\n','')
rep('<button class="btn coral" id="paySave">تسجيل</button>','<button class="btn coral" id="paySave">سداد</button>')
rep("$('pAmount').value='';$('pDate').value=todayStr();$('pNote').value='';\n","$('pAmount').value='';\n")
rep("  $('payHint').textContent=`المتبقي على ${d.person}: ${fmt(remaining(d))} ج.م — المبلغ هيتنقص من المتبقي (سداد جزئي أو كامل).`;\n","")
rep("$('payFull').onclick=()=>{const d=state.debts.find(x=>x.id===curDetail);if(d)$('pAmount').value=remaining(d);};\n","")
rep("date:$('pDate').value||todayStr(),note:$('pNote').value.trim()});","date:todayStr(),note:''});")
# ---- contact import (browser Contact Picker where supported, manual entry otherwise) ----
UI=P('<circle cx="12" cy="8" r="4"/><path d="M4 21v-1a6 6 0 0 1 6-6h4a6 6 0 0 1 6 6v1"/>')
rep("const IS_ANDROID=","const ICO_USER=%r;\nconst IS_ANDROID="%UI)
rep('placeholder="مثال: 01012345678" dir="ltr" style="text-align:right"></div>','placeholder="مثال: 01012345678" dir="ltr" style="text-align:right"><button type="button" class="btn ghost sm" id="pickContact" style="width:auto;margin-top:8px;padding:8px 14px;border-radius:12px;font-size:12.5px"></button></div>')
rep("/* ================= contact ================= */","""/* ================= contact import ================= */
$('pickContact').innerHTML=ICO_USER+'اختار من جهات الاتصال';
$('pickContact').onclick=async()=>{
  if(!('contacts' in navigator&&'ContactsManager' in window))return toast('اختيار جهة اتصال مش مدعوم في المتصفح ده، اكتب الرقم بإيدك');
  try{
    const r=await navigator.contacts.select(['name','tel'],{multiple:false});
    if(!r||!r.length)return;
    const tel=(r[0].tel||[])[0];
    if(!tel)return toast('جهة الاتصال دي من غير رقم');
    $('fPhone').value=tel.replace(/[\\s\\-().]/g,'');
    const nm=(r[0].name||[])[0];
    if(nm&&!$('fPerson').value.trim())$('fPerson').value=nm;
  }catch(e){toast('تعذّر فتح جهات الاتصال، اكتب الرقم بإيدك');}
};
/* ================= contact ================= */""")
