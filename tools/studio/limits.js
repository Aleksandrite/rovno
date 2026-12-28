'use strict';
function setupLimits(){
 const cfg=model.limits,defaults=info.defaults,slots=info.slots;
 const examples={limit:15000,spent:28530.14,balance:60730.76,reserves:0,periodDays:31,daysLeft:4,averageSpend:4343.85};
 const labels=['Лимит','Потрачено','Баланс','Резервы','Дней в периоде','Дней осталось','Средние траты за день'];
 let changed=0,answer=null,focused;
 const slot=()=>$('slot').value,method=()=>cfg.bindings[slot()];
 const sample=()=>Object.fromEntries(Object.keys(examples).map(k=>[k,Number($('test-'+k).value)]));
 function display(v){
  if(v==null||!Number.isFinite(+v))return '—';
  let [whole,fraction='']=String(v).split('.');
  if(cfg.group)whole=whole.replace(/\B(?=(\d{3})+(?!\d))/g,' ');
  const tail=cfg.format==='auto'?fraction.slice(0,2).replace(/0+$/,''):fraction.padEnd(2,'0').slice(0,+cfg.format);
  return whole+(tail?cfg.separator+tail:'')+(cfg.texts.unit?' '+cfg.texts.unit:'')
 }
 function cardDemo(){
  if(answer)resultText(answer);
  const s=sample(),due=s.limit>0&&s.spent>=s.limit,more=due&&s.spent>s.limit;
  const guide=answer?.guide??(slot()==='dailyLimit'?answer?.value:null);
  const vars={'норма':display(guide),'лимит':s.limit?display(s.limit):'—','траты':display(s.spent),
   'остаток':s.limit?display(Math.max(0,Math.round((s.limit-s.spent)*100)/100)):'—','период':s.periodDays,
   'дни':s.daysLeft+' дн.','числоДней':s.daysLeft,'резервы':display(s.reserves),'баланс':display(s.balance),
   'среднее':display(s.averageSpend),'дата':'31 декабря','статус':due?'Базовая норма':s.limit?'В лимите':'Лимит не задан',
   'потолок':display(answer?.cashCeiling),'совет':display(slot()==='dailyLimit'?null:answer?.value)};
  const txt=k=>cfg.texts[k].replace(/\{([^{}]+)\}/g,(all,x)=>vars[x]??all);
  $('headingDemo').textContent=txt(more?'over':due?'empty':'title');
  $('totalDemo').textContent=txt('main');$('totalDemo').style.color=due?'#ffbf77':'#46d883';
  $('captionDemo').textContent=txt('caption');
  $('adviceDemo').textContent=due?txt('caution'):s.limit&&slot()!=='dailyLimit'?txt('advice'):'';
  $('infoDemo').textContent=txt('infoTitle')+'\n'+txt(!s.limit?'infoNone':due?'infoOver':'info')+'\n'+txt('infoCap')
 }
 function stale(){
  changed++;answer=null;cardDemo();update();
  $('outcome').className='';$('outcome').textContent='Запустите расчёт для обновлённых данных'
 }
 function changePane(name){
  for(const b of document.querySelectorAll('[data-pane]')){
   b.classList.toggle('active',b.dataset.pane===name);$(b.dataset.pane).hidden=b.dataset.pane!==name
  }
  $('limitScroll').scrollTop=0
 }
 for(const b of document.querySelectorAll('[data-pane]'))b.onclick=()=>changePane(b.dataset.pane);
 function copyFields(){
  $('texts').replaceChildren();
  for(const [k,[name]] of Object.entries(info.fields)){
   if(k==='unit')continue;
   const label=el('label','',name),input=el('textarea');
   input.id='copy-'+k;input.rows=k.startsWith('info')&&k!=='infoTitle'?3:1;
   input.value=cfg.texts[k];input.maxLength=800;
   input.oninput=()=>{cfg.texts[k]=input.value;cardDemo();update()};
   input.onfocus=()=>{focused=input;$('adviceToken').hidden=k!=='advice'};
   label.append(input);$('texts').append(label)
  }
  focused=$('copy-main');
  for(const key of ['format','separator','group','unit']){
   const x=$(key),prop=key==='group'?'checked':'value',obj=key==='unit'?cfg.texts:cfg;
   x[prop]=obj[key];x.oninput=()=>{obj[key]=x[prop];cardDemo();update()}
  }
 }
 for(const name of [...info.tokens,'совет']){
  const text='{'+name+'}',b=button(text,()=>{
   focused.setRangeText(text,focused.selectionStart,focused.selectionEnd,'end');focused.oninput();focused.focus()
  });
  if(name==='совет'){b.id='adviceToken';b.hidden=true}
  $('chips').append(b)
 }
 $('resetCopy').onclick=()=>{
  if(!confirm('Восстановить исходные тексты карточки и формат суммы?'))return;
  for(const k of ['format','separator','group','texts'])cfg[k]=structuredClone(defaults[k]);
  copyFields();cardDemo();update()
 };
 $('toggleInfo').onclick=()=>$('infoDemo').hidden=!$('infoDemo').hidden;
 for(const [i,[k,val]] of Object.entries(examples).entries()){
  const label=el('label','',labels[i]),input=el('input');input.type='number';input.min=0;input.step=['periodDays','daysLeft'].includes(k)?1:.01;
  input.id='test-'+k;input.value=val;input.oninput=stale;
  label.append(input);$('testInputs').append(label)
 }
 function resetSample(){
  for(const [k,val] of Object.entries(examples))$('test-'+k).value=slot()!=='dailyLimit'&&k==='limit'?50000:val;
  stale()
 }
 $('exampleData').onclick=resetSample;
 for(const [k,[title]] of Object.entries(slots))$('slot').append(new Option(title,k));
 function docs(){
  const box=el('div','card');box.append(el('h3','','Переменные · контракт v1'),
   el('p','','Суммы передаются в рублях. Изменение типов или порядка параметров потребует новой версии контракта.'));
  const table=el('table','ref');
  for(const [i,row] of [['Имя','Тип','Назначение'],...info.params].entries()){
   const tr=el('tr');row.forEach(v=>tr.append(el(i?'td':'th','',v)));table.append(tr)
  }
  box.append(table);return box
 }
 function reference(){
  $('docs').replaceChildren(docs());$('inlineDocs').replaceChildren(docs());
  const built=el('div','card');built.append(el('h3','','Штатные расчёты и методы'));
  for(const [name,body] of Object.entries(cfg.methods)){
   const use=Object.keys(slots).filter(k=>cfg.bindings[k]===name).map(k=>slots[k][0]).join(', ');
   built.append(el('b','methodName',name+'(…) → Double'),el('p','',slots[name]?.[1]??'Пользовательская функция.'),el('p','','Назначение · '+(use||'пока не используется')));
   if(defaults.methods[name]!==body)built.append(el('pre','',body))
  }
  for(const [k,t] of [
   ['cashCeiling','Доступный баланс на оставшиеся дни, минимум ноль.'],
   ['baseRate','Лимит на день за весь период. При отсутствии лимита не задан.'],
   ['dailyGuide','Ориентир на сегодня после проверки результата dailyLimit или его замены.'],
   ['allowance(mode)','Совет с учётом платежей, резервов и режима. За один-два дня до конца дополнительный запас не вычитается. Без лимита или свободного остатка совет отсутствует.'],
   ['reductionSteps(actual, target)','План снижения фактических расходов к цели шагами до 10%.'],
   ['runway','На сколько дней хватит остатка при текущем темпе трат за неделю.']
  ])built.append(el('b','methodName',k),el('p','',t));
  built.append(el('p','','Эти расчёты выполнены в приложении. Функции песочницы получают только значения контракта. Финальный результат ограничивается ceiling и округляется вниз до копеек.'));
  $('docs').append(built)
 }
 function lines(){
  const before=Object.keys(cfg.methods).slice(0,Object.keys(cfg.methods).indexOf(method()));
  const start=7+before.reduce((n,k)=>n+cfg.methods[k].split('\n').length+3,0);
  $('numbers').textContent=$('source').value.split('\n').map((_,i)=>start+i).join('\n');
  $('numbers').style.height=$('source').clientHeight+'px';$('numbers').scrollTop=$('source').scrollTop
 }
 function showMethod(){
  const name=method();
  $('fn').replaceChildren(...Object.keys(cfg.methods).map(k=>new Option(k,k)));$('fn').value=name;
  $('methodHelp').textContent=slots[slot()][1];
  $('sig').replaceChildren('fun ',el('b','',name),'('+info.params.map(([k,t])=>k+': '+t).join(', ')+'): Double {');
  $('source').value=cfg.methods[name];$('source').maxLength=5000;
  $('dropFn').disabled=Object.hasOwn(slots,name);$('resetFn').disabled=!Object.hasOwn(defaults.methods,name);
  const count=Object.values(cfg.bindings).filter(x=>x===name).length;
  $('sourceNote').textContent='LimitMethods.kt · '+(count===1?'1 назначение':'Назначений · '+count);
  lines();reference();stale()
 }
 $('slot').onchange=()=>{
  if(slot()!=='dailyLimit'&&sample().limit<=sample().spent)toast('Для совета помощника увеличьте тестовый лимит или нажмите «Сбросить»');
  showMethod()
 };
 $('fn').onchange=()=>{cfg.bindings[slot()]=$('fn').value;showMethod()};
 $('source').onscroll=()=>$('numbers').scrollTop=$('source').scrollTop;
 $('source').oninput=()=>{cfg.methods[method()]=$('source').value;lines();stale()};
 $('source').onkeydown=e=>{if(e.key==='Tab'&&!e.shiftKey){e.preventDefault();e.target.setRangeText('    ',e.target.selectionStart,e.target.selectionEnd,'end');e.target.oninput()}};
 $('newFn').onclick=()=>{
  const name=prompt('Имя метода для расчёта «'+slots[slot()][0]+'»','myLimit');if(!name)return;
  if(!/^[a-z][A-Za-z0-9_]{0,47}$/.test(name)||name in cfg.methods||Object.keys(cfg.methods).length>=16){toast('Укажите уникальное латинское имя со строчной буквы. Максимум 16 методов.');return}
  cfg.methods[name]=cfg.methods[method()];cfg.bindings[slot()]=name;showMethod();$('source').focus()
 };
 $('dropFn').onclick=()=>{
  const name=method();if(Object.hasOwn(slots,name)||!confirm('Удалить '+name+' и вернуть его назначения к штатным методам?'))return;
  for(const k in cfg.bindings)if(cfg.bindings[k]===name)cfg.bindings[k]=k;
  delete cfg.methods[name];showMethod()
 };
 $('resetFn').onclick=()=>{if(confirm('Вернуть стандартное тело функции '+method()+'?')){cfg.methods[method()]=defaults.methods[method()];showMethod()}};
 function resultText(result){
  const out=$('outcome');
  out.className=result.fallback?'fail':'ok';
   out.textContent=(result.fallback?'Использовано штатное значение\n'+result.fallback:'Kotlin · '+method()+' → '+result.raw)+'\nШтатная сумма · '+display(result.standard)+'\nВерхняя граница · '+display(result.ceiling)+'\nИтог · '+display(result.value)
 }
 $('check').onclick=async()=>{
  const rev=changed;const out=$('outcome');out.className='';out.textContent='Компиляция Kotlin 2.1.10 и проверка байткода…';
  $('check').disabled=true;
  try{
   const result=await api('preview',{limits:cfg,sample:{...sample(),method:method(),slot:slot()},offline:$('offline').checked});
   if(rev!==changed)return;
   answer=result;cardDemo()
  }catch(e){if(rev===changed){out.className='fail';out.textContent=e.message;answer=null;cardDemo()}}
  finally{$('check').disabled=false;if(rev===changed)out.scrollIntoView({block:'nearest'})}
 };
 document.querySelector('[data-pane=docs]').addEventListener('click',reference);
 new ResizeObserver(lines).observe($('source'));
 copyFields();showMethod()
}
