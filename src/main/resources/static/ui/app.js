const byId = id => document.getElementById(id);
const content = byId('content');
const nav = document.querySelector('nav');
const notice = byId('notice');
let token = sessionStorage.getItem('stockflowToken') || '';
let active = 'dashboard';
let orderPage = 1;
let orderStatus = '';
let activeSession;
const lists={inventory:{page:1,filter:''},anomalies:{page:1,filter:''},proposals:{page:1,filter:''}};
const names = {
  dashboard:'运营概览', orders:'订单管理', inventory:'库存管理',
  anomalies:'异常处理', agent:'Agent 工作台', proposals:'审批中心'
};

function el(tag, text, className) {
  const node = document.createElement(tag);
  if (text !== undefined) node.textContent = String(text ?? '—');
  if (className) node.className = className;
  return node;
}

function safe(run) {
  return async event => {
    const button = event?.currentTarget;
    if (button?.tagName === 'BUTTON') button.disabled = true;
    notice.textContent = '';
    try { await run(event); }
    catch (error) { notice.textContent = error.message; }
    finally { if (button?.tagName === 'BUTTON') button.disabled = false; }
  };
}

function button(label, run, primary = false) {
  const node = el('button',label,primary ? 'primary' : '');
  node.type = 'button';
  node.addEventListener('click',safe(run));
  return node;
}

async function api(path, method = 'GET', data, extra = {}) {
  const headers = {...extra};
  if (token && path !== '/auth/login') headers.Authorization = 'Bearer ' + token;
  if (data !== undefined) headers['Content-Type'] = 'application/json';
  const response = await fetch('/api' + path, {
    method, headers, body: data === undefined ? undefined : JSON.stringify(data),
    signal:AbortSignal.timeout(55000)
  });
  const result = await response.json();
  if (!response.ok) {
    if (response.status === 401 && path !== '/auth/login') logout();
    throw new Error(result.message || result.code);
  }
  return result.data;
}

function panel(title, ...children) {
  const node = el('section',undefined,'panel');
  node.append(el('h2',title),...children);
  return node;
}

function table(columns, rows, actions) {
  const wrap = el('div',undefined,'table');
  const table = el('table');
  const head = el('tr');
  columns.forEach(column => head.append(el('th',column[1])));
  if (actions) head.append(el('th','操作'));
  const header = el('thead');
  header.append(head);
  const body = el('tbody');
  rows.forEach(row => {
    const line = el('tr');
    columns.forEach(([key]) => line.append(el('td',row[key]??'—')));
    if (actions) {
      const cell = el('td',undefined,'actions');
      cell.append(...actions(row));
      line.append(cell);
    }
    body.append(line);
  });
  if (!rows.length) {
    const line = el('tr');
    const cell = el('td','暂无记录');
    cell.colSpan = columns.length + Number(Boolean(actions));
    line.append(cell);
    body.append(line);
  }
  table.append(header,body);
  wrap.append(table);
  return wrap;
}

function form(fields, submitLabel, handler) {
  const node = el('form');
  for (const [name,label,value] of fields) {
    const input = el('input');
    input.name = name;
    input.required = true;
    input.value = value ?? '';
    const wrapper = el('label',label);
    wrapper.append(input);
    node.append(wrapper);
  }
  const submit = el('button',submitLabel,'primary');
  node.append(submit);
  node.addEventListener('submit', safe(async event => {
    event.preventDefault();
    submit.disabled = true;
    try { await handler(Object.fromEntries(new FormData(node))); }
    finally { submit.disabled = false; }
  }));
  return node;
}

function logout() {
  token = '';
  activeSession = undefined;
  sessionStorage.removeItem('stockflowToken');
  byId('login').hidden = false;
  byId('logout').hidden = true;
  byId('mode').textContent = '';
  content.replaceChildren();
  nav.replaceChildren();
}

async function go(page) {
  active = page;
  byId('title').textContent = names[page];
  nav.replaceChildren(...Object.entries(names).map(([id,label]) => {
    const node = button(label,() => go(id));
    if (id === active) node.classList.add('active');
    return node;
  }));
  const section = await views[page]();
  if (page === active && token) content.replaceChildren(section);
}

const dump = value => el('pre',typeof value === 'string' ? value : JSON.stringify(value,null,2));
const statuses = ['PENDING_PAYMENT','PAID','SHIPPED','COMPLETED','CANCELLED','CLOSED'];
async function loadPage(path,state,parameter) {
  const query=new URLSearchParams({page:state.page});
  if(state.filter) query.set(parameter,state.filter);
  let result=await api(path+'?'+query);
  if(!result.items.length && state.page>1) {
    state.page=1;
    query.set('page','1');
    result=await api(path+'?'+query);
  }
  return result;
}

function listToolbar(view,result,choices,label,...extra) {
  const state=lists[view];
  const toolbar=el('div',undefined,'toolbar');
  const filters=el('div',undefined,'list-filters');
  const select=el('select');
  select.setAttribute('aria-label',label);
  for(const [key,text] of Object.entries(choices)) {
    const option=el('option',text);
    option.value=key;
    select.append(option);
  }
  select.value=state.filter;
  select.onchange=safe(async()=>{state.filter=select.value;state.page=1;await go(view);});
  filters.append(select,...extra);
  toolbar.append(filters,pageButtons(view,result));
  return toolbar;
}

function pageButtons(view,result) {
  const state=lists[view];
  const pagination=el('div',undefined,'pagination');
  const previous=button('上一页',async()=>{state.page--;await go(view);});
  previous.disabled=result.page===1;
  const next=button('下一页',async()=>{state.page++;await go(view);});
  next.disabled=!result.hasNext;
  pagination.append(previous,el('span','第 '+result.page+' 页'),next);
  return pagination;
}

const views = {
  async dashboard() {
    const data = await api('/ops/dashboard');
    const section = el('div');
    const metrics = el('div',undefined,'metrics');
    for (const [key,label] of Object.entries({today:'今日订单',pending:'待履约',abnormal:'开放异常',lowStock:'低库存',approvals:'待审批'})) {
      const tile = el('div',label,'panel metric');
      tile.append(el('strong',data[key]));
      metrics.append(tile);
    }
    const bars = el('div');
    const max = Math.max(1,...data.distribution.map(row => row.orders));
    data.distribution.forEach(row => {
      const bar = el('label',row.status,'bar');
      const meter = el('meter');
      meter.max = max;
      meter.value = row.orders;
      bar.append(meter,el('span',row.orders));
      bars.append(bar);
    });
    if (!data.distribution.length) bars.append(el('p','近 24 小时暂无订单','muted'));
    section.append(metrics,panel('近 24 小时订单分布',bars));
    return section;
  },
  async orders() {
    const section = el('div');
    const query = 'page='+orderPage+(orderStatus?'&status='+orderStatus:'');
    const data = await api('/ops/orders?'+query);
    const detail = panel('订单详情');
    const select = el('select');
    select.setAttribute('aria-label','订单状态筛选');
    for (const value of ['',...statuses]) {
      const option=el('option',value||'全部状态');
      option.value=value;
      select.append(option);
    }
    select.value=orderStatus;
    select.onchange=safe(async () => { orderStatus=select.value; orderPage=1; await go('orders'); });
    const toolbar=el('div',undefined,'toolbar');
    const pagination=el('div',undefined,'pagination');
    pagination.append(button('上一页',async () => { orderPage=Math.max(1,orderPage-1); await go('orders'); }),
      el('span','第 '+orderPage+' 页'),button('下一页',async () => { if(data.items.length===20) orderPage++; await go('orders'); }));
    toolbar.append(select,pagination);
    const refresh = async id => {
      const result=await api('/ops/orders/'+id);
      detail.replaceChildren(el('h2','订单 '+id),dump(result.order),
        table([['old_status','原状态'],['new_status','新状态'],['created_at','时间']],result.history));
      const actions = el('div',undefined,'actions');
      const mutations = [
        ['模拟支付','/orders/'+id+'/demo-payment'],['取消','/orders/'+id+'/cancel'],
        ['发货','/admin/orders/'+id+'/ship'],['确认完成','/orders/'+id+'/complete'],
        ['关闭超时单','/ops/orders/'+id+'/close']
      ];
      actions.append(...mutations.map(([label,path]) => button(label,async () => { await api(path,'POST'); await refresh(id); })));
      detail.append(actions);
    };
    const create = form([['sku','商品 ID','1'],['qty','数量','1'],['recipient','收货人','演示用户'],
      ['address','地址','虚构路 5 号'],['phone','手机号','13812345678']], '创建订单',async values => {
      const data = await api('/orders','POST',{
        items:[{productId:Number(values.sku),quantity:Number(values.qty)}],
        recipient:values.recipient,address:values.address,phone:values.phone
      },{'Idempotency-Key':crypto.randomUUID()});
      await go('orders');
      notice.textContent='订单已创建 '+data.id;
    });
    const columns=[['id','订单号'],['status','状态'],['total','金额'],['createdAt','下单时间']];
    section.append(panel('订单列表',toolbar,table(columns,data.items,row=>[button('详情',()=>refresh(row.id))])),
      detail,panel('创建演示订单',create));
    return section;
  },
  async inventory() {
    const section=el('div');
    const state=lists.inventory;
    const data=await loadPage('/ops/inventory/page',state,'productId');
    const history=panel('库存流水');
    const columns=[['id','商品 ID'],['sku','SKU'],['name','商品'],['available_stock','可用'],
      ['reserved_stock','预占'],['version','版本'],['warning','风险']];
    const search=el('form',undefined,'list-filters');
    const input=el('input');
    input.type='number';
    input.min='1';
    input.value=state.filter;
    input.setAttribute('aria-label','按商品 ID 查询');
    input.placeholder='输入商品 ID';
    const filter=async value=>{state.filter=value;state.page=1;await go('inventory');};
    search.append(input,el('button','查询'),button('清除',()=>filter('')));
    search.onsubmit=safe(async event=>{event.preventDefault();await filter(input.value);});
    const toolbar=el('div',undefined,'toolbar');
    toolbar.append(search,pageButtons('inventory',data));
    const listing=table(columns,data.items.map(row=>({...row,warning:row.low_stock?'低库存':'正常'})),
      row=>[button('查看流水',async()=>{
        const result=await api('/ops/inventory/'+row.id+'/history');
        history.replaceChildren(el('h2','库存流水 '+row.sku),table(
          [['reason','原因'],['delta','可用变动'],['reservedDelta','预占变动'],['orderId','订单号'],['createdAt','时间']],result.items));
      })]);
    section.append(panel('SKU 库存',toolbar,listing),history);
    return section;
  },
  async anomalies() {
    const data=await loadPage('/ops/anomalies/page',lists.anomalies,'kind');
    const columns=[['kind','异常类型'],['risk','风险'],['order_id','订单号'],['product_id','商品 ID'],['detected_at','检测时间']];
    const toolbar=listToolbar('anomalies',data,{
      '':'All anomaly types',PAYMENT_EXPIRED:'PAYMENT_EXPIRED',FULFILLMENT_DELAY:'FULFILLMENT_DELAY',FULFILLMENT_FAILED:'FULFILLMENT_FAILED',
      RESERVATION_MISMATCH:'RESERVATION_MISMATCH',STOCK_UNAVAILABLE:'STOCK_UNAVAILABLE',LOW_STOCK:'LOW_STOCK'
    },'异常类型',button('立即扫描',async()=>{await api('/ops/scan','POST');await go('anomalies');},true));
    return panel('开放异常',toolbar,
      table(columns,data.items,row=>row.order_id?[button('让 Agent 分析',async()=>{
        await go('agent');
        byId('question').value='帮我分析订单 '+row.order_id;
        byId('question').focus();
      })]:[]));
  },
  async agent() {
    const view=el('div',undefined,'columns');
    const sessions=await api('/agent/sessions');
    const controls=el('div',undefined,'toolbar');
    const select=el('select');
    const placeholder=el('option','选择历史会话');
    placeholder.value='';
    select.append(placeholder);
    sessions.forEach(row=>{
      const option=el('option',row.id.slice(0,8)+' · '+row.created_at);
      option.value=row.id;
      select.append(option);
    });
    select.setAttribute('aria-label','会话');
    select.value=activeSession||'';
    const messages=el('div',undefined,'agent-messages');
    const trace=panel('执行轨迹与证据');
    const showExecution=async id=>{
      const result=await api('/agent/executions/'+id);
      trace.replaceChildren(el('h2','执行轨迹与证据'),el('p',result.execution.mode+' · '+result.execution.state),dump(result.execution.report));
      for(const tool of result.tools) {
        const details=el('details');
        details.append(el('summary',tool.tool+' · '+tool.state+' · '+tool.elapsed_ms+' ms'),dump(tool.parameters),dump(tool.evidence));
        trace.append(details);
      }
      if(result.proposals.length) trace.append(table([['id','待审批提案'],['kind','操作'],['state','状态']],result.proposals));
    };
    const showSession=async()=>{
      messages.replaceChildren();
      if (!activeSession) return;
      const history=await api('/agent/sessions/'+activeSession);
      history.messages.forEach(row=>{
        const fromUser=row.role==='USER';
        const message=el('article',undefined,fromUser?'agent-message agent-message-user':'agent-message');
        message.append(el('strong',fromUser?'Operator':'StockFlow Agent'),el('p',row.content,'agent-message-text'));
        if(!fromUser) message.append(button('查看本轮轨迹',()=>showExecution(row.execution_id)));
        messages.append(message);
      });
    };
    select.onchange=safe(async()=>{ activeSession=select.value || undefined; await showSession(); });
    const create=async()=>{const data=await api('/agent/sessions','POST'); activeSession=data.id;};
    controls.append(select,button('新会话',async()=>{await create(); await go('agent');}));
    const question=el('textarea');
    question.id='question';
    question.setAttribute('aria-label','输入运营问题');
    question.maxLength=1200;
    question.placeholder='例如，分析今天的异常订单';
    const presets=el('div',undefined,'agent-presets');
    for(const sample of ['检查库存不足风险','分析今天的异常订单']) presets.append(button(sample,()=>{question.value=sample;}));
    const send=button('运行分析',async()=>{
      const input=question.value.trim();
      if (!input) return;
      if(!activeSession) {
        await create();
        const option=el('option',activeSession.slice(0,8)+' · 当前会话');
        option.value=activeSession;
        select.append(option);
        select.value=activeSession;
      }
      notice.textContent='Agent 正在分析';
      const result=await api('/agent/sessions/'+activeSession+'/run','POST',{question:input});
      question.value='';
      await showSession();
      await showExecution(result.execution.id);
      notice.textContent='';
    },true);
    await showSession();
    const composer=el('div',undefined,'agent-composer');
    composer.append(presets,question,send);
    view.append(panel('StockFlow Agent',controls,messages,composer),trace);
    return view;
  },
  async proposals() {
    const data=await loadPage('/agent/proposals/page',lists.proposals,'state');
    const toolbar=listToolbar('proposals',data,{
      '':'All proposal statuses',PENDING_APPROVAL:'PENDING_APPROVAL',APPROVED:'APPROVED',EXECUTING:'EXECUTING',
      EXECUTED:'EXECUTED',REJECTED:'REJECTED',FAILED:'FAILED',EXPIRED:'EXPIRED'
    },'审批状态');
    const cols=[['id','提案 ID'],['kind','操作'],['order_id','关联订单'],['reason','提案原因'],['state','审批状态'],
      ['approver','审批人'],['result','执行结果'],['expires_at','失效时间']];
    return panel('操作提案',toolbar,table(cols,data.items,row=>row.state==='PENDING_APPROVAL'
      ? [button('同意并执行',()=>decide(row.id,true),true),button('拒绝',()=>decide(row.id,false))]:[]));
  }
};

async function decide(id,approve) {
  if (!confirm(approve?'确认审批并执行此提案？':'确认拒绝此提案？')) return;
  await api('/agent/proposals/'+id+'/decision','POST',{approve});
  await go('proposals');
}

async function enter() {
  const config=await api('/agent/mode');
  byId('mode').textContent=config.mode;
  byId('login').hidden=true;
  byId('logout').hidden=false;
  await go('dashboard');
}

byId('logout').onclick=logout;
byId('login-form').addEventListener('submit',safe(async event=>{
  event.preventDefault();
  const loginForm=event.currentTarget;
  const data=await api('/auth/login','POST',Object.fromEntries(new FormData(loginForm)));
  token=data.accessToken;
  sessionStorage.setItem('stockflowToken',token);
  loginForm.reset();
  try { await enter(); }
  catch(error) { logout(); throw error; }
}));
if(token) safe(enter)();


