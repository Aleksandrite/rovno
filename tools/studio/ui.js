'use strict';
const $=id=>document.getElementById(id);
const paths={
 chat:'M21 11a9 8 0 0 1-9 8 10 10 0 0 1-4-.7L3 20l1.5-4A8 8 0 0 1 3 11a9 8 0 0 1 18 0M8 11h.2M12 11h.2M16 11h.2',
 speed:'M3 17a10 10 0 1 1 18 0M12 14l5-6M5 11h1m6-6v1m6 5h1M10 15a2 2 0 1 0 4 0 2 2 0 1 0-4 0',
 box:'M12 2l9 5v10l-9 5-9-5V7zM3 7l9 5 9-5m-9 5v10M7.5 4.5l9 5',
 save:'M5 3h12l4 4v13a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V5q0-2 2-2M7 3v6h10V3M7 21v-8h10v8',
 search:'M18 10a7.5 7.5 0 1 1-15 0 7.5 7.5 0 1 1 15 0M16 16l5 5',
 undo:'M9 4L3 10l6 6M4 10h10q7 0 7 9',redo:'M15 4l6 6-6 6m5-6H10q-7 0-7 9',
 keeper:'M12 2L3.5 6v6q0 6 8.5 10 8.5-4 8.5-10V6zM8 12l3 3 5-6',
 free:'M17 12a5 5 0 1 1-10 0 5 5 0 1 1 10 0M12 1v2m0 18v2M1 12h2m18 0h2M4 4l1.5 1.5m13 13L20 20M4 20l1.5-1.5m13-13L20 4',
 balance:'M12 3v18m-5 0h10M3 6h18M6 6l-4 9q4 4 8 0zM18 6l-4 9q4 4 8 0z',
 user:'M3 3l19 9-19 9 3-9zm3 9h15',trash:'M3 6h18M9 6V3h6v3m-10 0 1 15h12l1-15M10 10v7m4-7v7',
 eye:'M2 12Q12 -3 22 12 12 27 2 12M15 12a3 3 0 1 1-6 0 3 3 0 1 1 6 0',close:'M5 5l14 14M5 19L19 5',
 play:'M6 3l14 9-14 9z',folder:'M2 6q0-2 2-2h6l2 3h8q2 0 2 2v9q0 2-2 2H4q-2 0-2-2z',
 restore:'M3 4v6h6M3 10a9 9 0 1 1 1 7',stop:'M5 5h14v14H5z'
};
function icon(key){
 const svg=document.createElementNS('http://www.w3.org/2000/svg','svg');
 for(const [k,v] of Object.entries({viewBox:'0 0 24 24',fill:'none',stroke:'currentColor','stroke-width':1.8,'stroke-linecap':'round','stroke-linejoin':'round','aria-hidden':true}))svg.setAttribute(k,v);
 const path=document.createElementNS(svg.namespaceURI,'path');path.setAttribute('d',paths[key]);svg.append(path);return svg
}
function el(tag,cls='',text=''){const e=document.createElement(tag);e.className=cls;e.textContent=text;return e}
function button(label,fn,cls='',key){
 const b=el('button',cls,label);if(key)b.prepend(icon(key));b.onclick=fn;return b
}
document.querySelectorAll('[data-icon]').forEach(x=>x.prepend(icon(x.dataset.icon)));
const token=location.hash.slice(1);
async function api(url,data={}){
 const r=await fetch('/'+url,{method:'POST',headers:{'X-Studio':token,'Content-Type':'application/json'},body:JSON.stringify(data)});
 if(r.status===403)throw Error('Откройте ссылку из окна запуска Студии.');
 const v=await r.json();if(!r.ok)throw Error(v.error);return v
}
let timer;
function toast(text){$('toast').hidden=false;$('toast').textContent=text;clearTimeout(timer);timer=setTimeout(()=>$('toast').hidden=true,2800)}
function error(e){$('error').hidden=false;$('error').textContent=e.message+'   ×';$('toast').hidden=true}
$('error').onclick=()=>$('error').hidden=true;
let info,model,base,keys,groups,tab='script',group,playing=0,serial=0,dirty=false,busy=false,running=false,selected;
const role={'Хранитель':'keeper','Балансирующий':'balance','Щедрый':'free','Ответ':'user'};
const historyBack=[],historyNext=[];
const snapshot=()=>JSON.stringify([model.edits,model.times,model.version,model.code,model.limits,model.messages]);
const item=k=>extra(k)?extraItem(extra(k)):info.catalog[k],value=k=>model.edits[k]??item(k).text,time=k=>model.times[k]??info.times[k][1];
function update(){
 dirty=snapshot()!==base;
 $('state').textContent=running?'Идёт сборка…':dirty?'Есть изменения':'Сохранено';
 $('save').disabled=running||busy||!dirty;$('run').disabled=running||busy;
 $('undo').disabled=!historyBack.length;$('redo').disabled=!historyNext.length;
 $('versionHint').textContent=model.code<info.data.code?'Код ниже исходного. Обновление поверх этой версии недоступно.':'';
}
const extra=k=>k?.startsWith('extra-')?model.messages[Number(k.slice(6))]:null;
const extraKeys=(anchor,side)=>model.messages.flatMap((m,i)=>m.anchor===anchor&&m.side===side?['extra-'+i]:[]);
const expandKeys=list=>list.flatMap(k=>[...extraKeys(k,'before'),k,...extraKeys(k,'after')]);
function rebuildKeys(){keys=expandKeys(Object.keys(info.catalog))}
function extraItem(m){
 return {role:m.role,group:info.catalog[m.anchor].group,text:m.text,title:(m.side==='before'?'До · ':'После · ')+info.anchors[m.anchor]}
}
function changedMessages(next,anchor,focus){
 historyBack.push([anchor,model.messages,next]);historyNext.length=0;
 model.messages=next;rebuildKeys();update();
 $('who').value=$('query').value='';showGroup(item(anchor).group);
 const key=focus==null?anchor:'extra-'+focus;
 document.querySelector('[data-id="'+key+'"]')?.scrollIntoView({block:'nearest'});
 selected=key;preview(key)
}
function messageEditor(anchor,index=null){
 const old=model.messages[index];
 const dialog=el('dialog','messageEditor'),form=el('form'),buttons=el('div','actions');
 const speaker=el('select'),side=el('select'),point=el('select'),body=el('textarea');
 const field=(title,x)=>{const label=el('label','',title);label.append(x);form.append(label)};
 form.append(el('h3','',old?'Изменить сообщение':'Добавить сообщение'));
 for(const name of Object.keys(role).slice(0,3))speaker.append(new Option(name,name));
 const choices=Object.keys(info.anchors);
 for(const g of groups){
  const block=el('optgroup');block.label=g;
  for(const key of choices.filter(k=>item(k).group===g))block.append(new Option(info.anchors[key],key));
  if(block.children.length)point.append(block)
 }
 point.value=old?.anchor??(choices.includes(anchor)?anchor:choices.find(k=>item(k).group===group)??choices[0]);
 speaker.value=old?.role??(role[$('who').value]&&role[$('who').value]!=='user'?$('who').value:item(point.value).role);
 side.append(new Option('После','after'),new Option('До','before'));side.value=old?.side??'after';
 field('Кто пишет',speaker);field('Положение',side);field('Реплика в диалоге',point);
 body.rows=4;body.maxLength=1500;body.required=true;body.value=old?.text??'';body.placeholder='Введите текст сообщения';
 field('Сообщение',body);
 form.append(el('p','','Каждая строка появится отдельным пузырём. Текст показывается как есть, когда диалог доходит до этого шага.'));
 const cancel=button('Отмена',()=>dialog.close());cancel.type='button';
 const ok=el('button','primary',old?'Применить':'Добавить');ok.type='submit';buttons.append(cancel,ok);form.append(buttons);
 form.onsubmit=e=>{
  e.preventDefault();if(!body.value.trim()){body.focus();return}
  const next=model.messages.slice(),i=old?index:next.length;
  next[i]={anchor:point.value,side:side.value,role:speaker.value,text:body.value.trim()};
  dialog.close();changedMessages(next,point.value,i)
 };
 dialog.append(form);document.body.append(dialog);dialog.onclose=()=>dialog.remove();dialog.showModal();body.focus()
}
function messageCard(k){
 const m=extra(k),a=item(k),idx=Number(k.slice(6)),c=el('article','card ownMessage '+role[m.role]),head=el('div','meta');
 c.dataset.id=k;head.append(avatar(role[m.role]),el('b','',a.role),el('small','',a.title),el('span','modified','Добавлено'));
 const controls=el('div','actions'),siblings=extraKeys(m.anchor,m.side);
 for(const [delta,title] of [[-1,'Выше'],[1,'Ниже']]){
  const other=siblings[siblings.indexOf(k)+delta];
  if(!other)continue;
  controls.append(button(title,()=>{
   const next=model.messages.slice(),j=Number(other.slice(6));
   [next[idx],next[j]]=[next[j],next[idx]];changedMessages(next,m.anchor,j)
  }))
 }
 controls.append(button('Изменить',()=>messageEditor(m.anchor,idx)),button('Удалить',()=>{
  changedMessages(model.messages.filter((_,i)=>i!==idx),m.anchor);toast('Сообщение удалено. Можно отменить.')
 },'','trash'));
 const text=el('div','addedText',m.text);text.onclick=()=>messageEditor(m.anchor,idx);
 c.append(head,text,controls);return c
}

function record(key,newText){
 const old=value(key);if(old===newText)return;
 historyBack.push([key,old,newText]);if(historyBack.length>300)historyBack.shift();
 historyNext.length=0;edit(key,newText)
}
function edit(key,text){
 if(text===item(key).text)delete model.edits[key];else model.edits[key]=text;
 update();sidebar()
}
function undo(redo=false){
 const h=redo?historyNext:historyBack,a=h.pop();if(!a)return;
 (redo?historyBack:historyNext).push(a);
 if(Array.isArray(a[1])){model.messages=a[redo?2:1];rebuildKeys();update()}else edit(a[0],a[redo?2:1]);
 $('who').value=$('query').value='';showGroup(item(a[0]).group);
 document.querySelector('[data-id="'+a[0]+'"]')?.scrollIntoView({block:'nearest'})
}
function matches(k){
 const a=item(k),q=$('query').value.trim().toLowerCase();
 return (!$('who').value||a.role===$('who').value)&&[value(k),a.text,a.role,a.title].join(' ').toLowerCase().includes(q)
}
function belongs(k,g){
 if(g==='Все ветки')return true;
 if(g==='Изменённые')return !!extra(k)||k in model.edits&&value(k)!=='';
 if(g==='Удалённые')return value(k)==='';
 return item(k).group===g
}
function sidebar(){
 for(const [id,names] of [['groups',['Все ветки',...groups]],['filters',['Изменённые','Удалённые']]]){
  $(id).replaceChildren();
  for(const name of names){
   const b=button(name,()=>showGroup(name),group===name?'active':'');
   b.append(el('span','',keys.filter(k=>matches(k)&&belongs(k,name)).length));$(id).append(b)
  }
 }
}
function showGroup(name){group=name;sidebar();$('scroll').scrollTop=0;render()}
function avatar(who){const a=el('span','avatar '+who);a.append(icon(who));return a}
function card(k){
 if(extra(k))return messageCard(k);
 const a=item(k),who=role[a.role],c=el('article','card '+who),meta=el('div','meta'),tools=el('div','tools');
 c.dataset.id=k;const mod=el('span','modified',k in model.edits?'Изменено':'');
 meta.append(avatar(who),el('b','',a.role),el('small','',a.title),mod,tools);c.append(meta);
 if(info.anchors[k]){
  const add=button('+ Сообщение',()=>messageEditor(k),'inlineAdd');add.title='Добавить сообщение';tools.append(add)
 }
 const reset=button('',()=>{record(k,a.text);render()},'','restore');reset.title='Вернуть исходный текст';reset.hidden=!(k in model.edits);tools.append(reset);
 if(!value(k)){mod.textContent='Удалено';c.append(el('div','deleted',a.text));return c}
 const del=button('',()=>{
  const route=info.routes.find(r=>r.includes(k)&&r.every(x=>x===k||!value(x)));
  if(route){toast('Для продолжения нужен хотя бы один вариант · '+route.map(x=>item(x).text).join(' / '));return}
  record(k,'');render();toast('Удалено из сценария. Можно отменить.')
 },'','trash');
 del.title='Удалить';if(info.routes.some(r=>r.length===1&&r[0]===k)){del.disabled=true;del.title='Обязательный элемент. Можно изменить текст.'}
 tools.append(del);
 const input=el('textarea');input.value=value(k);input.maxLength=1500;input.setAttribute('aria-label',a.role+' · '+a.title);input.rows=who==='user'?1:2;
 function resize(){input.style.height='auto';input.style.height=Math.min(340,input.scrollHeight+3)+'px'}
 requestAnimationFrame(resize);
 input.onfocus=()=>{selected=k;preview(k)};
 input.oninput=()=>{
  record(k,input.value);mod.textContent=k in model.edits?'Изменено':'';reset.hidden=!(k in model.edits);
  resize();preview(k)
 };
 c.append(input);
 const foot=el('div','foot');
 for(const name of new Set(a.text.match(/\{[а-яё]+\}/g)||[])){
  const b=button(name,()=>{input.setRangeText(name,input.selectionStart,input.selectionEnd,'end');input.focus();input.oninput()});
  b.title='Вставить переменную';foot.append(b)
 }
 c.append(foot);return c
}
function render(){
 const list=keys.filter(k=>matches(k)&&belongs(k,group));
 $('heading').textContent=group;$('subtitle').textContent='Шаблонов · '+list.length+'   /   Всего · '+keys.length;
 $('cards').replaceChildren(...list.map(card));
 if(!list.length)$('cards').append(el('p','','Здесь пока нет реплик'));
 selected=list[0];preview(selected)
}
const samples={дни:'31',период:'месяц',периода:'месяца',дата:'31 декабря',имя:'Анна',лимит:'15 000 ₽',сумма:'12 146,15 ₽',резерв:'12 146,15 ₽',остаток:'60 730,76 ₽',среднее:'4 343,85 ₽',платежи:'2 000 ₽',долг:'2 000 ₽',норма:'483,87 ₽',разница:'2 703,97 ₽',минимум:'4 858,46 ₽',срок:'3 месяца',перерасход:'13 530,14 ₽',снижение:'2 853,01 ₽',шаг:'около 10%',шаги:'три шага.',расходы:'28 530,14 ₽',цель:'Вернёмся к цели постепенно.',от:'1',до:'3',всего:'7',расчёт:'15 000 ₽ ÷ 31 ≈ 483,87 ₽',ограничение:'',резервы:'Отложено 12 146,15 ₽.',совет:'По возможности воздержитесь от трат.'};
function example(k){
 if(extra(k))return extra(k).text;
 if(k==='simpleSummary')return value(k).replaceAll('{лимит}','15 500 ₽').replaceAll('{дни}','31').replaceAll('{норма}','500 ₽');
 if(['debtSave','debtBalance','debtFree'].includes(k))
  return value(k).replaceAll('{срок}',k==='debtFree'?'Срок возврата — 30 декабря\n':'Срок возврата — 30 декабря. ')
   .replace(/\{([а-яё]+)\}/g,(all,x)=>samples[x]??all);
 return value(k).replace(/\{([а-яё]+)\}/g,(all,x)=>x==='ответ'?value(k==='buyYesInfo'?'yes':'no'):samples[x]??all)
}
function scene(key){
 const baseList=baseScene(extra(key)?.anchor??key);
 return tab==='motion'?baseList:expandKeys(baseList)
}
function baseScene(key){
 if(tab==='motion')return ['helloFree','intro','start','roles'];
 if(!key)return [];
 if(item(key).group==='Знакомство'){
  if(['roleSave','roleBalance','roleFree','editHint'].includes(key))return ['editHint','roleSave','roleBalance','roleFree','start'];
  return ['helloSave','helloBalance','helloFree','intro','start','roles']
 }
 const list=keys.filter(k=>item(k).group===item(key).group);
 return [key,...list.filter(k=>k!==key&&item(k).role==='Ответ'&&value(k)&&!k.endsWith('Hidden')).slice(0,2)]
}
function addMsg(k,text,first=true){
 const a=item(k),who=role[a.role],line=el('div','msg '+who),b=el('div','bubble');line.dataset.message=k;
 if(who!=='user'){
  const av=avatar(who);if(!first)av.style.visibility='hidden';line.append(av);
  if(first)b.append(el('b','',a.role))
 }
 b.append(document.createTextNode(text));line.append(b);$('chat').append(line);return line
}
function playLabel(on){$('play').replaceChildren(icon(on?'stop':'play'),on?'Стоп':'Запустить')}
function preview(key){
 serial++;playing=0;playLabel(false);$('chat').replaceChildren();$('people').textContent='4 участника';
 if(tab==='build'||tab==='limits')return;
 const list=scene(key);
 if(list.includes('helloSave'))$('chat').append(el('div','sys','Чат «Строим бюджет 🧱» создан'));
 for(const k of list){
  if(!value(k))continue;
  const lines=item(k).role==='Ответ'?[example(k)]:example(k).split('\n');
  lines.forEach((v,i)=>{if(v.trim())addMsg(k,v,!i)})
 }
 $('sample').textContent=tab==='motion'?'Печать, выбор, выделение и удаление ответа':'Примеры на условных данных · без переходов';
 if(extra(key))$('chat').querySelector('[data-message="'+key+'"]')?.scrollIntoView({block:'nearest'});
 if(key&&['start','roles'].includes(key))$('chat').scrollTop=$('chat').scrollHeight;
}
async function play(){
 if(playing){preview(selected);return}
 const id=++serial;playing=id;playLabel(true);
 const chat=$('chat');chat.replaceChildren();
 const delay=async ms=>{await new Promise(r=>setTimeout(r,ms));if(serial!==id)throw 'cancel'};
 function reveal(line){
  line.animate([{opacity:0,transform:'translateY(8px)'},{opacity:1,transform:'none'}],time('appearMs'));
  chat.scrollTop=chat.scrollHeight
 }
 try{
  if(tab==='motion'){
   chat.animate([{transform:'translateY(100%)'},{transform:'none'}],time('slideMs'));await delay(time('slideMs'));
   $('people').textContent='1 участник';
   let count=1;for(const name of Object.keys(role).slice(0,3)){
    await delay(time('joinMs'));const row=el('div','sys',name+' вступил в чат');chat.append(row);reveal(row);$('people').textContent=(++count)+' участника'
   }
  }
  const replies=[];let first=true;
  for(const k of scene(selected)){
   if(!value(k))continue;
   if(item(k).role==='Ответ'){replies.push(k);continue}
   let index=0;
   for(const text of example(k).split('\n').filter(Boolean)){
    if(!first)await delay(time('pauseMs'));first=false;
    const dots=el('div','sys',item(k).role+' печатает •••');chat.append(dots);chat.scrollTop=chat.scrollHeight;
    dots.animate([{opacity:.3},{opacity:1},{opacity:.3}],time('typingMs'));await delay(time('typingMs'));dots.remove();reveal(addMsg(k,text,!index++))
   }
  }
  await delay(time('answersMs'));const rows=replies.map(k=>addMsg(k,example(k)));rows.forEach(reveal);
  if(tab==='motion'&&rows.length){
   await delay(time('appearMs')+400);
   const row=rows.at(-1),others=rows.slice(0,-1),dy=rows[0].offsetTop-row.offsetTop;
   for(const option of others)option.animate([{opacity:1},{opacity:0}],{duration:time('replyMs')*.6,fill:'forwards'});
   row.animate([{transform:'none'},{transform:'scale(1.055) translateY(-5px)',offset:.23},
    {transform:'translateY('+(dy-8)+'px)',offset:.82},{transform:'translateY('+dy+'px)'}],
    {duration:time('replyMs'),easing:'ease-in-out'});
   await delay(time('replyMs'));others.forEach(r=>r.remove());rows.splice(0,others.length);
   await delay(350);row.style.background='#6b8ffc40';row.animate([{opacity:.3},{opacity:1}],time('selectMs'));
   await delay(time('selectMs')+400);row.animate([{background:'#6b8ffc40'},{background:'transparent'}],time('dismissMs'));
   await delay(time('dismissMs'));row.style.background='';
   for(const r of rows.reverse()){
    r.animate([{opacity:1},{opacity:0,transform:'translateY(-12px) scale(.94)'}],{duration:time('eraseMs'),fill:'forwards'});
    await delay(time('staggerMs'))
   }
   await delay(time('eraseMs')+400);preview(selected)
  }
 }catch(e){if(e!=='cancel')throw e}finally{if(serial===id){playing=0;playLabel(false)}}
}
function setTime(k,n){
 const [,normal,low,high]=info.times[k];n=Math.max(low,Math.min(high,Math.round(n)));
 if(n===normal)delete model.times[k];else model.times[k]=n;
 update()
}
function timings(){
 $('sliders').replaceChildren();$('presets').replaceChildren();
 for(const [name,rate] of [['Медленно',.65],['Обычно',1],['Быстро',1.6],['Очень быстро',2.5]]){
  const b=button(name,()=>{for(const [k,[,n]] of Object.entries(info.times))setTime(k,n/rate);timings();preview()});
  if(Object.keys(info.times).every(k=>time(k)===Math.round(info.times[k][1]/rate)))b.className='active';
  $('presets').append(b)
 }
 for(const [k,[title,normal,min,max]] of Object.entries(info.times)){
  const line=el('div','slider'),r=el('input'),n=el('input'),label=el('label','',title);
  r.type='range';n.type='number';n.id=k;label.htmlFor=k;
  for(const x of [r,n]){x.min=min;x.max=max;x.value=time(k);x.setAttribute('aria-label',title)}
  r.oninput=()=>{setTime(k,+r.value);n.value=r.value;document.querySelector('#presets .active')?.classList.remove('active')};
  n.onchange=()=>{setTime(k,+n.value);r.value=n.value=time(k);document.querySelector('#presets .active')?.classList.remove('active')};
  const b=button('',()=>{setTime(k,normal);timings()},'','restore');b.title='Вернуть '+normal+' мс';
  line.append(label,r,n,el('small','','мс'),b);$('sliders').append(line)
 }
}
function changeTab(next){
 tab=next;
 for(const b of document.querySelectorAll('nav button')){
  b.classList.toggle('active',b.dataset.tab===tab);$(b.dataset.tab).hidden=b.dataset.tab!==tab
 }
 $('preview').hidden=tab==='build'||tab==='limits';
 if(tab==='script')render();else preview()
}
async function submit(build){
 if(busy||running)return;
 $('error').hidden=true;
 if(build&&$('kind').value==='release'&&!confirm('Сохранить изменения и подписать релиз '+model.version+' ('+model.code+') локальным ключом?'))return;
 busy=true;$('save').textContent='Компиляция…';update();const submitted=snapshot();
 try{
  const result=await api(build?'build':'save',{...model,kind:$('kind').value,offline:$('offline').checked});
  model.revision=result.revision;base=submitted;
  if(build){running=true;statusPoll()}else toast('Изменения записаны в проект')
 }catch(e){error(e)}finally{busy=false;$('save').replaceChildren(icon('save'),'Сохранить');update()}
}
async function statusPoll(){
 try{
  const j=await api('status');running=j.state==='running';update();
  if(j.state!=='idle'){
   $('log').textContent=j.log.join('\n');$('log').scrollTop=$('log').scrollHeight;
   $('progress').textContent=running?'Сборка…':j.state==='done'?'Готово · '+j.file:'Ошибка сборки';
   if(running)setTimeout(statusPoll,900)
  }
 }catch(e){error(e);if(running)setTimeout(statusPoll,3000)}
}
function kindHint(){
 $('kindHint').textContent=$('kind').value==='parallel'?'Отдельное приложение с тестовой подписью. Устанавливается рядом с основной версией.':'Основной пакет ru.rovno.finance. Требуется ключ разработчика. Публикация не выполняется.'
}
async function init(){
 info=await api('init');model=structuredClone(info.data);base=snapshot();rebuildKeys();
 groups=[...new Set(keys.map(k=>item(k).group))];group=groups[0];
 for(const r of Object.keys(role))$('who').append(new Option(r==='Ответ'?'Ответы пользователя':r,r));
 $('query').oninput=$('who').onchange=()=>showGroup($('query').value||$('who').value?'Все ветки':groups[0]);
 $('addMessage').onclick=()=>messageEditor(extra(selected)?.anchor??selected);
 $('undo').onclick=()=>undo();$('redo').onclick=()=>undo(true);
 $('version').value=model.version;$('code').value=model.code;
 $('version').oninput=()=>{model.version=$('version').value.trim();update()};
 $('code').oninput=()=>{model.code=Number($('code').value);update()};
 $('plus').onclick=()=>{$('code').stepUp();$('code').oninput()};
 $('kind').onchange=kindHint;kindHint();
 for(const [name,ok] of Object.entries(info.checks)){
  const row=el('div','check'+(ok?'':' missing'),name);row.append(el('span','',ok?'Готово':'Не найден'));$('checks').append(row)
 }
 for(const b of document.querySelectorAll('nav button'))b.onclick=()=>changeTab(b.dataset.tab);
 $('play').onclick=play;$('save').onclick=()=>submit(false);$('run').onclick=()=>submit(true);$('folder').onclick=()=>api('folder').catch(error);
 window.onbeforeunload=e=>{if(dirty){e.preventDefault();e.returnValue=''}};
 document.addEventListener('keydown',e=>{if((e.ctrlKey||e.metaKey)&&e.code==='KeyS'){e.preventDefault();if(dirty)submit(false)}});
 setupLimits();sidebar();timings();render();update();statusPoll()
}
init().catch(error)
