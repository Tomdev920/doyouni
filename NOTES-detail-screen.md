# Person/debt detail screen — spec lifted from the web build (ghost-worker-9afa4244.html, 09:00 deploy)

## CSS (u units, 1u = 1px at 390 wide)
/* detail screen */
.slotline{font-size:calc(10.4*var(--u));font-weight:500;color:var(--muted);margin-top:calc(5*var(--u))}
/* ---------- contacts picker ---------- */
.pickb{width:calc(26*var(--u));height:calc(26*var(--u));display:flex;align-items:center;justify-content:center;
  color:var(--navy-2);flex:none;background:none;border:0;padding:0}
.pickb svg{width:calc(15*var(--u));height:calc(15*var(--u))}
.perm{text-align:center;padding:calc(26*var(--u)) calc(8*var(--u))}
.perm-ic{width:calc(56*var(--u));height:calc(56*var(--u));border-radius:50%;background:var(--soft);
  display:flex;align-items:center;justify-content:center;margin:0 auto calc(12*var(--u));color:var(--navy-2)}
.perm-ic svg{width:calc(24*var(--u));height:calc(24*var(--u))}
.perm-t{margin:0;font-size:calc(13.5*var(--u));font-weight:700}
.perm-s{margin:calc(6*var(--u)) auto calc(16*var(--u));max-width:calc(250*var(--u));font-size:calc(11.6*var(--u));
  font-weight:500;color:var(--body-2);line-height:1.7}
.pgroup{padding:calc(11*var(--u)) 0 calc(3*var(--u));font-size:calc(10.9*var(--u));font-weight:700;color:var(--muted)}
#pkList{flex:1;min-width:0}
.pitem{display:flex;align-items:center;gap:calc(10*var(--u));width:100%;text-align:start;padding:calc(9.5*var(--u)) 0;
  border-bottom:1px solid var(--note-border);background:none;border-inline:0;border-top:0}
.pitem .pav{width:calc(34*var(--u));height:calc(34*var(--u));border-radius:50%;background:var(--soft);color:var(--navy-2);
  display:flex;align-items:center;justify-content:center;font-size:calc(12.4*var(--u));font-weight:700;flex:none}
.pitem .pn{flex:1;min-width:0;font-size:calc(12.8*var(--u));font-weight:600;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.pitem .pp{font-size:calc(11*var(--u));font-weight:500;color:var(--muted);direction:ltr;flex:none}
.pwrap{display:flex;gap:calc(6*var(--u));align-items:flex-start}
.prail{position:static;flex:none;width:calc(20*var(--u));display:flex;flex-direction:column;align-items:center;gap:calc(2*var(--u));padding-top:calc(6*var(--u));z-index:1;background:none}
.prail button{width:calc(18*var(--u));height:calc(16*var(--u));font-size:calc(9.4*var(--u));font-weight:700;
  color:var(--navy-2);display:flex;align-items:center;justify-content:center;background:none;border:0}
.det-line{display:flex;justify-content:space-between;gap:calc(10*var(--u));font-size:calc(11.6*var(--u));font-weight:500;
  color:var(--body-2);padding:calc(4*var(--u)) 0}
.det-line b{font-weight:700;color:var(--ink)}
.break{background:var(--soft);border:1px solid var(--note-border);border-radius:var(--r-input);padding:calc(8*var(--u)) calc(13*var(--u));margin-top:calc(10*var(--u))}
.move{display:flex;align-items:center;gap:calc(9.5*var(--u));background:var(--card);border:1px solid var(--field-border);
  border-radius:var(--r-input);padding:calc(9.5*var(--u)) calc(12*var(--u));margin-bottom:calc(7*var(--u))}
.move .mv-ic{width:calc(30*var(--u));height:calc(30*var(--u));border-radius:calc(10*var(--u));display:flex;
  align-items:center;justify-content:center;flex:none}
.move .mv-ic svg{width:calc(14*var(--u));height:calc(14*var(--u))}
.move.inc .mv-ic{background:var(--coral-bg);color:var(--coral-d)}
.move.pay .mv-ic{background:var(--green-bg);color:var(--green-d)}
.move .mv-t{flex:1;min-width:0;font-size:calc(12.4*var(--u));font-weight:700}
.move .mv-d{font-size:calc(10.2*var(--u));font-weight:500;color:var(--muted);margin-top:calc(2*var(--u))}
.move .mv-x{color:var(--muted);width:calc(26*var(--u));height:calc(26*var(--u));display:flex;align-items:center;justify-content:center}
.move .mv-x svg{width:calc(13*var(--u));height:calc(13*var(--u))}
.det-acts{display:flex;gap:calc(8.7*var(--u));margin-top:calc(12*var(--u))}
.det-acts .btn-row{flex:1;margin:0;font-size:calc(12.4*var(--u))}
.msg .adv{margin-top:calc(8*var(--u));font-size:calc(12.1*var(--u));font-weight:500;line-height:1.75;color:var(--body-2)}
.composer{position:fixed;bottom:calc(114.4*var(--u));left:50%;transform:translateX(-50%);width:calc(100% - 43.4*var(--u));
  max-width:calc(430px - 43.4*var(--u));height:calc(55.5*var(--u));background:var(--card);border-radius:calc(27.7*var(--u));
  box-shadow:var(--sh-composer);display:flex;align-items:center;padding:0 calc(6.1*var(--u)) 0 calc(7*var(--u));gap:calc(8*var(--u));z-index:15}
.composer input{flex:1;min-width:0;border:0;background:none;outline:none;font-size:calc(12.5*var(--u));font-weight:500;text-align:right}
.composer input::placeholder{color:var(--muted)}
.send{width:calc(41*var(--u));height:calc(41*var(--u));border-radius:50%;background:var(--navy);color:var(--on-navy);

## Markup / render function
/* ================= detail ================= */
let curDetail=null;
let detMode = 'pay';
function dayWordAr(n){ return n===1?'يوم':n===2?'يومين':n+' '+(n<=10?'أيام':'يوم'); }
function remLineOf(d){
  if(d.remind===false) return 'مقفول';
  const c=remCfg(d);
  const before=c.before.length? c.before.slice().sort((a,b)=>b-a).map(dayWordAr).join('، ') : 'مفيش';
  const over=c.overTimes? (c.overTimes===1?'مرة في اليوم':c.overTimes+' مرات في اليوم') : 'مفيش';
  return 'مفعّل — قبل الموعد بـ '+before+' · يوم السداد '+c.dueTimes+' مرات · بعد الموعد '+over;
}
function movesOf(d){
  const out=[];
  (d.payments||[]).forEach((p,i)=>out.push({inc:false,i:i,o:p}));
  (d.increases||[]).forEach((p,i)=>out.push({inc:true,i:i,o:p}));
  return out.sort((a,b)=>String(a.o.date||'')<String(b.o.date||'')?1:-1);
}
function openDetail(id){
  const d=state.debts.find(x=>x.id===id); if(!d) return;
  curDetail=id; detMode='pay';
  const c=catOf(d), rem=remaining(d), tot=totalOf(d), paid=paidOf(d), addT=Math.max(0,tot-d.amount);
  const moves=movesOf(d);
  const settled=isSettled(d);
  const reg=(d.createdAt?fmtDate(d.createdAt):'—');
  const dueTxt=d.dueDate?fmtDate(d.dueDate):'من غير موعد سداد';
  const prioTxt=['عادية','مهمة','عالية'][prioOf(d)];
  const rows=moves.map(m=>'<div class="move '+(m.inc?'inc':'pay')+'">'+
      '<span class="mv-ic">'+(m.inc?ICO.plus:ICO.minus)+'</span>'+
      '<span class="mv-t">'+(m.inc?'زيادة + ':'سداد − ')+fmt(m.o.amount||0)+' ج.م'+
        '<span class="mv-d">'+esc(fmtDate(m.o.date||todayStr()))+((m.o.note)?' · '+esc(m.o.note):'')+'</span></span>'+
      '<button class="mv-x" data-delmove="'+(m.inc?'inc':'pay')+'" data-mi="'+m.i+'" aria-label="حذف">'+ICO.trash+'</button>'+
    '</div>').join('');

  $('detTitle').textContent=d.person;
  $('detBody').innerHTML=
    '<div class="det-line" style="padding-top:0"><span>'+esc(d.direction==='toMe'?'فلوس ليك عنده':'فلوس عليك ليه')+'</span>'+
      (settled?'<b style="color:var(--green-d)">اتسدد بالكامل</b>':'<b>'+fmt(rem)+' ج.م متبقي</b>')+'</div>'+
    '<div class="break">'+
      '<div class="det-line"><span>المبلغ الأصلي</span><b>'+fmt(d.amount)+' ج.م</b></div>'+
      '<div class="det-line"><span>زيادات</span><b style="color:'+(addT?'var(--coral-d)':'var(--ink)')+'">'+(addT?'+ ':'')+fmt(addT)+' ج.م</b></div>'+
      '<div class="det-line"><span>الإجمالي</span><b>'+fmt(tot)+' ج.م</b></div>'+
      '<div class="det-line"><span>المسدد لحد دلوقتي</span><b style="color:var(--green-d)">'+fmt(paid)+' ج.م</b></div>'+
      '<div class="det-line"><span>المتبقي</span><b style="color:var(--coral-d)">'+fmt(rem)+' ج.م</b></div>'+
    '</div>'+
    '<div class="det-line" style="margin-top:calc(10*var(--u))"><span>سُجّل '+esc(reg)+'</span><span>السداد '+esc(dueTxt)+'</span></div>'+
    '<div class="det-line"><span>الأولوية</span><b>'+prioTxt+'</b></div>'+
    '<div class="det-line"><span>التذكير</span><b style="font-weight:500;color:var(--body-2)">'+esc(remLineOf(d))+'</b></div>'+
    '<div class="card-chips" style="margin-top:calc(10*var(--u))"><span class="chip'+(isShop(d)?' shop':'')+'">'+ICO[c.icon]+esc(c.label)+'</span>'+
      (d.phone?'<span class="chip">'+esc(d.phone)+'</span>':'')+'</div>'+
    (d.notes?'<label class="lbl">ملاحظة</label><div class="note" style="text-align:right">'+esc(d.notes)+'</div>':'')+
    '<div class="det-acts">'+
      '<button class="btn-row soft" id="detInc">زيادة المبلغ</button>'+
      '<button class="btn-row solid" id="detPayRow">سداد / تنقيص</button>'+
    '</div>'+
    '<div class="det-acts">'+
      '<button class="btn-row soft" id="detSettle">اتسدد بالكامل</button>'+
      (d.phone?'<button class="btn-row soft" id="detContact" style="color:var(--green-d)">تواصل مع '+esc(d.person)+'</button>':'')+
    '</div>'+
    '<div id="payBox" class="hidden"><label class="lbl" id="payLbl">مبلغ السداد</label>'+
      '<div class="inp num"><input id="payAmt" type="number" inputmode="decimal" placeholder="0"></div>'+
      '<label class="lbl">التاريخ</label>'+
      '<div class="inp tap"><span class="val" id="payDateTxt">—</span><span class="ibox" data-ico="cal"></span>'+
      '<input type="date" id="payDate" class="ovinp"></div>'+
      '<label class="lbl">ملاحظة (اختياري)</label>'+
      '<div class="inp"><input id="payNote" placeholder="مثال: دفعة أولى" autocomplete="off"></div>'+
      '<div class="det-acts"><button class="btn-row solid" id="paySave">حفظ الحركة</button>'+
      '<button class="btn-row soft" id="payCancel">إلغاء</button></div></div>'+
    '<div style="display:flex;align-items:center;justify-content:space-between;margin-top:calc(16*var(--u))">'+
      '<span class="lbl" style="margin:0">سجل الحركات ('+moves.length+')</span></div>'+
    '<div style="margin-top:calc(8*var(--u))">'+(moves.length?rows:'<div class="det-line" style="justify-content:center;color:var(--muted)">مفيش حركات متسجلة لسه.</div>')+'</div>'+
    '<div class="det-acts" style="margin-top:calc(16*var(--u))">'+
      '<button class="btn-row soft" id="detEdit">'+ICO.edit+' تعديل</button>'+
      (d.dueDate?'<button class="btn-row soft" id="detIcs">'+ICO.cal+' إضافة للتقويم</button>':'')+
      '<button class="btn-row soft" id="detDel" style="color:var(--coral-d)">'+ICO.trash+' حذف</button>'+
    '</div>';

  const openBox=(mode)=>{
    detMode=mode;
    const box=$('payBox'); box.classList.remove('hidden');
    $('payLbl').textContent = mode==='inc' ? 'قيمة الزيادة' : 'مبلغ السداد';
    $('payAmt').value=''; $('payNote').value='';
    $('payDate').value=todayStr(); $('payDateTxt').textContent=fmtDate(todayStr());
    $('payDate').onchange=()=>{$('payDateTxt').textContent=fmtDate($('payDate').value||todayStr());};
    $('payAmt').focus();
  };
  $('detInc').onclick=()=>openBox('inc');
  $('detPayRow').onclick=()=>openBox('pay');
  $('payCancel').onclick=()=>$('payBox').classList.add('hidden');
  $('paySave').onclick=()=>{
