(() => {
  const KEY = "mall-practice-sess";
  const MODE_KEY = "mall-practice-api-mode";

  const $ = (id) => document.getElementById(id);
  const app = $("app");
  const topbar = $("topbar");
  const toastEl = $("toast");

  let refreshing = null;

  function sess() {
    try {
      return JSON.parse(localStorage.getItem(KEY) || "{}");
    } catch {
      return {};
    }
  }

  function saveSess(s) {
    localStorage.setItem(KEY, JSON.stringify(s || {}));
    renderHello();
  }

  function apiMode() {
    if (location.port === "" || location.port === "80") {
      return localStorage.getItem(MODE_KEY) || "nginx";
    }
    return localStorage.getItem(MODE_KEY) || "gw";
  }

  function bases() {
    if (apiMode() === "direct") {
      return {
        user: "http://localhost:8081/user",
        goods: "http://localhost:8082/goods",
        order: "http://localhost:8083/order",
      };
    }
    if (apiMode() === "gw") {
      return {
        user: "http://localhost:9000/api/user",
        goods: "http://localhost:9000/api/goods",
        order: "http://localhost:9000/api/order",
      };
    }
    return {
      user: "/api/user",
      goods: "/api/goods",
      order: "/api/order",
    };
  }

  function toast(msg) {
    toastEl.hidden = false;
    toastEl.textContent = msg;
    clearTimeout(toast.t);
    toast.t = setTimeout(() => {
      toastEl.hidden = true;
    }, 2400);
  }

  function atExpired(token) {
    if (!token) {
      return true;
    }
    try {
      const payload = JSON.parse(atob(token.split(".")[1].replace(/-/g, "+").replace(/_/g, "/")));
      return !payload.exp || payload.exp * 1000 < Date.now() + 5000;
    } catch {
      return true;
    }
  }

  function loggedIn() {
    return Boolean(sess().refreshToken);
  }

  function go(hash) {
    location.hash = hash;
  }

  function applyTokens(data) {
    const prev = sess();
    saveSess({
      accessToken: data.accessToken,
      refreshToken: data.refreshToken,
      userId: data.userId,
      username: data.username || prev.username,
    });
  }

  async function refreshAccessToken() {
    if (refreshing) {
      return refreshing;
    }
    const current = sess();
    if (!current.refreshToken) {
      return false;
    }
    refreshing = (async () => {
      try {
        const res = await fetch(bases().user + "/refresh", {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ refreshToken: current.refreshToken }),
        });
        const parsed = await res.json();
        if (parsed && parsed.code === 200 && parsed.data && parsed.data.accessToken) {
          applyTokens(parsed.data);
          return true;
        }
        return false;
      } catch {
        return false;
      } finally {
        refreshing = null;
      }
    })();
    return refreshing;
  }

  async function ensureAccessToken() {
    const s = sess();
    if (!s.refreshToken) {
      return false;
    }
    if (!atExpired(s.accessToken)) {
      return true;
    }
    return refreshAccessToken();
  }

  function headers(json) {
    const h = {};
    if (json) {
      h["Content-Type"] = "application/json";
    }
    const s = sess();
    if (s.accessToken) {
      h.Authorization = "Bearer " + s.accessToken;
    }
    if (s.userId) {
      h["X-User-Id"] = String(s.userId);
    }
    return h;
  }

  function isUnauthorized(res, parsed) {
    return res.status === 401 || (parsed && parsed.code === 401);
  }

  async function api(method, url, body, retried) {
    if (!url.includes("/login") && !url.includes("/register") && !url.includes("/refresh")) {
      const ok = await ensureAccessToken();
      if (!ok) {
        saveSess({});
        sessionStorage.setItem("returnTo", location.hash || "#/goods");
        go("#/login");
        throw new Error("未登录");
      }
    }
    const res = await fetch(url, {
      method,
      headers: headers(body !== undefined),
      body: body !== undefined ? JSON.stringify(body) : undefined,
    });
    const text = await res.text();
    let parsed;
    try {
      parsed = JSON.parse(text);
    } catch {
      parsed = { code: res.status, msg: text };
    }
    if (!retried && !url.includes("/refresh") && isUnauthorized(res, parsed) && sess().refreshToken) {
      if (await refreshAccessToken()) {
        return api(method, url, body, true);
      }
      saveSess({});
      sessionStorage.setItem("returnTo", location.hash || "#/goods");
      go("#/login");
      throw new Error("登录已失效");
    }
    if (!res.ok || (parsed.code !== undefined && parsed.code !== 200)) {
      throw new Error(parsed.msg || ("请求失败 " + res.status));
    }
    return parsed.data;
  }

  function orderStatus(s) {
    return ({ 0: "待支付", 1: "已支付", 2: "已取消" }[s] || ("状态" + s));
  }

  function renderHello() {
    const s = sess();
    const el = $("hello");
    if (el) {
      el.textContent = s.username ? "Hi, " + s.username : "";
    }
  }

  function setNav(name) {
    document.querySelectorAll("[data-nav]").forEach((a) => {
      a.classList.toggle("active", a.dataset.nav === name);
    });
  }

  function requireLogin() {
    if (loggedIn()) {
      return true;
    }
    sessionStorage.setItem("returnTo", location.hash || "#/goods");
    go("#/login");
    return false;
  }

  function route() {
    const hash = (location.hash || "#/goods").replace(/^#/, "") || "/goods";
    const parts = hash.split("/").filter(Boolean);
    const page = parts[0] || "goods";
    const needAuth = page !== "login";
    if (needAuth && !requireLogin()) {
      return;
    }
    topbar.hidden = page === "login";
    renderHello();
    if (page === "login") {
      renderLogin();
      return;
    }
    if (page === "orders") {
      setNav("orders");
      renderOrders();
      return;
    }
    if (page === "me") {
      setNav("me");
      renderMe();
      return;
    }
    if (page === "goods" && parts[1]) {
      setNav("goods");
      renderDetail(parts[1]);
      return;
    }
    setNav("goods");
    renderGoods();
  }

  function renderLogin() {
    topbar.hidden = true;
    app.innerHTML = `
      <div class="login-wrap">
        <div class="login-card">
          <h1>秒杀商城</h1>
          <p>登录页不校验 Token。其它页面未登录会跳到这里；AT 过期会静默续期。</p>
          <div class="tabs">
            <button type="button" class="on" data-tab="login">登录</button>
            <button type="button" data-tab="reg">注册</button>
          </div>
          <div id="login-form">
            <label>用户名</label>
            <input id="username" value="u01" />
            <label>密码</label>
            <input id="password" type="password" value="123456" />
            <div id="reg-extra" hidden>
              <label>手机号</label>
              <input id="phone" value="13800000001" />
            </div>
            <div class="err" id="login-err"></div>
            <button class="btn block" type="button" id="submit">进入商城</button>
            <div class="mode">
              API
              <select id="api-mode">
                <option value="nginx">生产：Nginx :80</option>
                <option value="gw">直连网关 :9000</option>
                <option value="direct">直连服务 8081/8082</option>
              </select>
            </div>
          </div>
        </div>
      </div>`;
    $("api-mode").value = apiMode();
    $("api-mode").onchange = (e) => localStorage.setItem(MODE_KEY, e.target.value);
    let tab = "login";
    app.querySelectorAll("[data-tab]").forEach((btn) => {
      btn.onclick = () => {
        tab = btn.dataset.tab;
        app.querySelectorAll("[data-tab]").forEach((b) => b.classList.toggle("on", b === btn));
        $("reg-extra").hidden = tab !== "reg";
        $("submit").textContent = tab === "reg" ? "注册并登录" : "进入商城";
      };
    });
    $("submit").onclick = async () => {
      const err = $("login-err");
      err.textContent = "";
      $("submit").disabled = true;
      try {
        if (tab === "reg") {
          await api("POST", bases().user + "/register", {
            username: $("username").value,
            password: $("password").value,
            phone: $("phone").value,
          });
        }
        const data = await api("POST", bases().user + "/login", {
          username: $("username").value,
          password: $("password").value,
        });
        applyTokens(data);
        const back = sessionStorage.getItem("returnTo") || "#/goods";
        sessionStorage.removeItem("returnTo");
        go(back.startsWith("#/login") ? "#/goods" : back);
      } catch (e) {
        err.textContent = e.message || String(e);
      } finally {
        $("submit").disabled = false;
      }
    };
  }

  async function renderGoods() {
    app.innerHTML = `<h2>商品列表</h2><div class="empty">加载中…</div>`;
    try {
      const page = await api("GET", bases().goods + "/list?current=1&size=20");
      const records = (page && page.records) || [];
      if (!records.length) {
        app.innerHTML = `<h2>商品列表</h2><div class="empty">暂无商品</div>`;
        return;
      }
      app.innerHTML = `<h2>商品列表</h2><div class="grid"></div>`;
      const grid = app.querySelector(".grid");
      records.forEach((g) => {
        const a = document.createElement("a");
        a.className = "card";
        a.href = "#/goods/" + g.id;
        a.innerHTML = `
          <div class="thumb">🛒</div>
          <div class="body">
            <h3>${escapeHtml(g.name)}</h3>
            <div class="price">¥${g.price}</div>
            <div class="muted">库存 ${g.stock ?? "-"}</div>
          </div>`;
        grid.appendChild(a);
      });
    } catch (e) {
      app.innerHTML = `<h2>商品列表</h2><div class="empty">${escapeHtml(e.message)}</div>`;
    }
  }

  async function renderDetail(id) {
    app.innerHTML = `<div class="empty">加载中…</div>`;
    try {
      const [detail, seckill] = await Promise.all([
        api("GET", bases().goods + "/" + id),
        api("GET", bases().goods + "/seckill/" + id).catch(() => null),
      ]);
      const price = seckill && seckill.seckillPrice != null ? seckill.seckillPrice : detail.price;
      app.innerHTML = `
        <div class="detail">
          <div class="hero">⚡</div>
          <div class="panel">
            <span class="seckill-tag">秒杀</span>
            <h2>${escapeHtml(detail.name)}</h2>
            <div><span class="big-price">¥${price}</span>
              ${seckill ? `<span class="origin">¥${detail.price}</span>` : ""}</div>
            <p class="muted">${escapeHtml(detail.description || "限时秒杀，每人限购 1 件")}</p>
            <p class="muted">秒杀库存 ${seckill && seckill.stock != null ? seckill.stock : (detail.stock ?? "-")}
              ${seckill && seckill.startTime ? `<br/>${seckill.startTime} ~ ${seckill.endTime}` : ""}</p>
            <button class="btn" type="button" id="buy">立即秒杀</button>
            <p class="err" id="buy-err"></p>
          </div>
        </div>`;
      $("buy").onclick = async () => {
        $("buy").disabled = true;
        $("buy-err").textContent = "";
        try {
          const order = await api("POST", bases().order + "/seckill", { goodsId: Number(id) });
          toast("下单成功 " + (order && order.orderNo ? order.orderNo : ""));
          go("#/orders");
        } catch (e) {
          $("buy-err").textContent = e.message || String(e);
        } finally {
          $("buy").disabled = false;
        }
      };
    } catch (e) {
      app.innerHTML = `<div class="empty">${escapeHtml(e.message)}</div>`;
    }
  }

  async function renderOrders() {
    app.innerHTML = `<h2>我的订单</h2><div class="empty">加载中…</div>`;
    try {
      const page = await api("GET", bases().order + "/list?current=1&size=20");
      const records = (page && page.records) || [];
      if (!records.length) {
        app.innerHTML = `<h2>我的订单</h2><div class="empty">暂无订单，去商品里秒杀一件吧</div>`;
        return;
      }
      app.innerHTML = `<h2>我的订单</h2>
        <div class="panel"><table>
          <thead><tr><th>订单号</th><th>商品</th><th>金额</th><th>状态</th></tr></thead>
          <tbody></tbody>
        </table></div>`;
      const tb = app.querySelector("tbody");
      records.forEach((o) => {
        const tr = document.createElement("tr");
        tr.innerHTML = `<td>${escapeHtml(o.orderNo)}</td><td>${o.goodsId}</td>
          <td>¥${o.amount}</td><td>${orderStatus(o.status)}</td>`;
        tb.appendChild(tr);
      });
    } catch (e) {
      app.innerHTML = `<h2>我的订单</h2><div class="empty">${escapeHtml(e.message)}
        <div class="muted">第 3 天再启 Order 服务后即可看到订单</div></div>`;
    }
  }

  async function renderMe() {
    app.innerHTML = `<h2>个人信息</h2><div class="empty">加载中…</div>`;
    try {
      const info = await api("GET", bases().user + "/info");
      app.innerHTML = `<h2>个人信息</h2>
        <div class="panel kv">
          <b>用户 ID</b><span>${info.userId}</span>
          <b>用户名</b><span>${escapeHtml(info.username)}</span>
          <b>手机</b><span>${escapeHtml(info.phone || "-")}</span>
          <b>状态</b><span>${info.status === 1 ? "正常" : info.status}</span>
        </div>`;
    } catch (e) {
      app.innerHTML = `<h2>个人信息</h2><div class="empty">${escapeHtml(e.message)}</div>`;
    }
  }

  function escapeHtml(s) {
    return String(s ?? "")
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;");
  }

  $("btn-logout").onclick = async () => {
    try {
      await api("POST", bases().user + "/logout");
    } catch {
      /* still clear local */
    }
    saveSess({});
    go("#/login");
  };

  window.addEventListener("hashchange", route);
  if (!location.hash) {
    location.hash = loggedIn() ? "#/goods" : "#/login";
  } else {
    route();
  }
})();
