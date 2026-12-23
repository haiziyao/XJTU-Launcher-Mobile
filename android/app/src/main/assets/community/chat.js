(() => {
  'use strict';
  const channels = new Map([['lobby', '综合大厅'], ['netlab', '计网与 Rust'], ['life', '交大生活']]);
  const params = new URLSearchParams(location.search);
  const app = document.getElementById('app');
  const icon = d => '<svg width="21" height="21" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="' + d + '"/></svg>';
  app.innerHTML = `
    <header>
      <a class="circle" aria-label="返回社区" href="/_community/back">${icon('M15 6l-6 6 6 6')}</a>
      <div class="heading"><h1>聊天室</h1><span>校园频道</span></div>
      <button class="circle" id="find" aria-label="搜索消息">${icon('M17 10a7 7 0 1 1-14 0 7 7 0 1 1 14 0m-2 5 6 6')}</button>
      <button id="profile" class="circle" aria-label="修改昵称"></button>
    </header>
    <nav aria-label="频道"></nav>
    <div id="filter" hidden><input type="search" aria-label="关键词" placeholder="搜索最近 60 条消息" maxlength="500"><button>取消</button></div>
    <section role="log" aria-label="最近消息" tabindex="0"></section>
    <div role="status" id="status"></div>
    <form id="composer">
      <input aria-label="消息" placeholder="说点什么…" autocomplete="off" maxlength="500" enterkeyhint="send">
      <button aria-label="发送" class="circle" disabled>${icon('M12 20V4m-7 7 7-7 7 7')}</button>
    </form>
    <dialog aria-labelledby="rename-title">
      <form><h2 id="rename-title">修改昵称</h2>
        <input aria-label="昵称" maxlength="24" autocomplete="off" required>
        <div><button type="button">取消</button><button type="submit">保存</button></div>
      </form>
    </dialog>`;
  const $ = selector => app.querySelector(selector);
  const list = $('section'), field = $('#composer input'), sendButton = $('#composer button');
  const search = $('#filter input'), dialog = $('dialog'), nameField = $('dialog input');
  const drafts = new Map(), sending = new Set(), errors = new Map(), history = new Map();
  let channel, activeRead, timer, disconnected = false;
  let nick = window.chatPrefs?.nick || '交大同学';
  const mine = new Set(window.chatPrefs?.mine || []);
  function saveProfile() {
    try { window.prompt('save-chat', JSON.stringify({nick, mine: [...mine].slice(-200)})); }
    catch { /* A storage failure must never cause the message to be sent again. */ }
  }
  function element(parent, tag, text, cls) {
    const node = document.createElement(tag);
    if (cls) node.className = cls;
    if (text) node.textContent = text;
    parent.appendChild(node);
    return node;
  }
  function render(force = false) {
    const follow = force || list.scrollHeight - list.scrollTop - list.clientHeight < 65;
    const previous = list.scrollTop;
    const fragment = document.createDocumentFragment();
    const query = search.value.trim().toLowerCase();
    let last = 0;
    for (const m of history.get(channel) || []) {
      if (query && ![m.author, m.content].some(v => v.toLowerCase().includes(query))) continue;
      const own = mine.has(m.id);
      if (!last || m.created_at - last >= 300) {
        const date = new Date(m.created_at * 1000);
        const day = date.toDateString() === new Date().toDateString() ? '今天' : (date.getMonth() + 1) + '月' + date.getDate() + '日';
        element(fragment, 'time', day + '　' + date.toTimeString().slice(0, 5));
      }
      last = m.created_at;
      const row = element(fragment, 'article', '', own ? 'mine' : '');
      const avatar = element(row, 'span', [...m.author][0], 'avatar');
      avatar.dataset.tone = String(m.author.codePointAt(0) % 4);
      const body = element(row, 'div');
      if (!own) element(body, 'small', m.author);
      element(body, 'p', m.content);
    }
    if (!fragment.childNodes.length) {
      const empty = history.has(channel) ? (query ? '没有找到匹配的消息' : '还没有消息，来打个招呼吧。')
        : (disconnected ? '暂时无法获取消息' : '正在加载消息…');
      element(fragment, 'div', empty, 'empty');
    }
    list.replaceChildren(fragment);
    list.scrollTop = follow ? list.scrollHeight : previous;
  }
  function controls() {
    sendButton.disabled = sending.has(channel) || !field.value.trim();
    $('#status').textContent = errors.get(channel) || (disconnected ? '连接中断，正在重试…' : '');
  }
  async function request(url, controller, payload) {
    const timeout = setTimeout(() => controller.abort(), 15000);
    try {
      const options = { signal: controller.signal, cache: 'no-store', redirect: 'error' };
      if (payload) Object.assign(options, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(payload) });
      const response = await fetch(url, options);
      if (!response.ok) throw Error();
      return await response.json();
    } finally { clearTimeout(timeout); }
  }
  function stop() {
    clearTimeout(timer);
    if (activeRead) activeRead.abort();
    activeRead = null;
  }
  async function refresh(force = false) {
    stop();
    if (document.hidden) return;
    const read = activeRead = new AbortController();
    try {
      const data = await request('/api/messages?channel=' + channel, read);
      if (read !== activeRead) return;
      if (data.channel !== channel || !Array.isArray(data.messages) ||
          !data.messages.every(m => Number.isSafeInteger(m.id) && typeof m.author === 'string' &&
          typeof m.content === 'string' && Number.isFinite(m.created_at))) throw Error();
      disconnected = false;
      if (force || JSON.stringify(history.get(channel)) !== JSON.stringify(data.messages)) {
        const first = !history.has(channel);
        history.set(channel, data.messages);
        render(force || first);
      }
    } catch {
      if (read !== activeRead) return;
      disconnected = true;
      if (!history.has(channel)) render();
    } finally {
      if (read === activeRead) {
        controls();
        timer = setTimeout(() => refresh(), disconnected ? 5000 : 2000);
      }
    }
  }
  function select(key) {
    if (channel === key) return;
    channel = key;
    disconnected = false;
    for (const button of $('nav').children) button.setAttribute('aria-pressed', String(button.value === key));
    field.value = drafts.get(key) || '';
    $('#filter').hidden = true;
    search.value = '';
    controls();
    render(true);
    refresh();
  }
  field.oninput = () => {
    drafts.set(channel, field.value);
    errors.delete(channel);
    controls();
  };
  $('#composer').onsubmit = async event => {
    event.preventDefault();
    const key = channel, raw = field.value;
    if (!raw.trim() || sending.has(key)) return;
    sending.add(key);
    errors.delete(key);
    controls();
    try {
      const result = await request('/api/messages', new AbortController(), { channel: key, author: nick, content: raw.trim() });
      if (!Number.isSafeInteger(result.id)) throw Error();
      mine.add(result.id);
      saveProfile();
      if (drafts.get(key) === raw) drafts.delete(key);
      if (key === channel) {
        field.value = drafts.get(key) || '';
        search.value = '';
        $('#filter').hidden = true;
        refresh(true);
      }
    } catch {
      errors.set(key, '未确认发送结果，草稿已保留。请先核对消息。');
    } finally {
      sending.delete(key);
      if (key === channel) controls();
    }
  };
  $('#profile').textContent = [...nick][0];
  $('#profile').onclick = () => {
    nameField.value = nick;
    dialog.showModal();
    nameField.select();
  };
  $('dialog button').onclick = () => dialog.close();
  $('dialog form').onsubmit = event => {
    event.preventDefault();
    nick = nameField.value.trim() || '交大同学';
    $('#profile').textContent = [...nick][0];
    saveProfile();
    dialog.close();
  };
  $('#find').onclick = $('#filter button').onclick = () => {
    $('#filter').hidden = !$('#filter').hidden;
    if ($('#filter').hidden) { search.value = ''; render(true); }
    else search.focus();
  };
  search.oninput = () => render(true);
  for (const [key, label] of channels) {
    const button = element($('nav'), 'button', label);
    button.value = key;
    button.onclick = () => select(key);
  }
  document.addEventListener('visibilitychange', () => document.hidden ? stop() : refresh());
  select(channels.has(params.get('channel')) ? params.get('channel') : 'lobby');
  if (params.get('action') === 'search') $('#find').click();
  if (params.get('action') === 'rename') $('#profile').click();
})();
