package com.vian.agent.core.web

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/**
 * 浏览器页面操作脚本的构造与结果解析。
 *
 * 全部是纯函数，不碰 WebView——所以能在 JVM 单测里逐条验证。
 * 所有注入脚本均保持纯 ES5 语法（兼容车机 Chromium 109 WebView），
 * 所有外部参数经 [jsString] 转义，所有脚本返回普通 JS 对象（不调用 `JSON.stringify`）。
 */
object BrowserScripts {

    /** 正文最大字符数。超了截断并标 truncated——不然一个长页面能撑爆模型上下文。 */
    const val MAX_CONTENT_CHARS = 8_000

    /** 单次操作结果的统一 JSON 键。 */
    object Keys {
        const val STATUS = "status"
        const val URL = "url"
        const val TITLE = "title"
        const val CONTENT = "content"
        const val TRUNCATED = "truncated"
        const val DETAIL = "detail"
        const val FOUND = "found"
        const val TAG = "tag"
        const val LABEL = "label"
        const val TREE = "tree"
        const val NODE_COUNT = "nodeCount"
    }

    /** 状态取值。 */
    object Status {
        const val OK = "ok"
        const val NOT_FOUND = "not_found"
        const val NO_CONTENT = "no_content"
        const val LOADING = "loading"
        const val ERROR = "error"
    }

    // ---------------------------------------------------------------- 读正文

    /**
     * 抽当前页正文。
     *
     * 取正文优先 `<article>` → `<main>` → `<body>`，剥掉 script/style 等非内容节点；
     * 回退到 `<body>` 时再尝试去除 nav/footer/aside/广告区域噪声（若去除后变空则回退保留）。
     */
    fun readPage(): String = """
(function(){
  try {
    var href = location.href || '';
    if (href.indexOf('chrome-error://') === 0 || href.indexOf('chrome://') === 0) {
      return {status: 'error', detail: '页面加载失败，当前是浏览器的错误页', url: href};
    }
    function clean(el, stripChrome) {
      var c = el.cloneNode(true);
      var junk = c.querySelectorAll('script,style,noscript,iframe,svg,template');
      for (var i = 0; i < junk.length; i++) {
        if (junk[i].parentNode) { junk[i].parentNode.removeChild(junk[i]); }
      }
      if (stripChrome) {
        var noise = c.querySelectorAll('nav,footer,aside,[role="navigation"],[role="banner"],[role="contentinfo"],[aria-hidden="true"],.ad,.ads,.advertisement');
        for (var j = 0; j < noise.length; j++) {
          if (noise[j].parentNode) { noise[j].parentNode.removeChild(noise[j]); }
        }
      }
      return (c.innerText || c.textContent || '')
        .replace(/\s+\n/g, '\n')
        .replace(/\n{3,}/g, '\n\n')
        .trim();
    }
    var article = document.querySelector('article');
    var main = document.querySelector('main');
    var root = article || main || document.body;
    if (!root) {
      return {status: 'loading', detail: '页面尚未渲染出内容'};
    }
    var isBodyFallback = (!article && !main);
    var text = clean(root, isBodyFallback);
    if (!text && isBodyFallback) {
      text = clean(root, false);
    }
    if (!text) { return {status: 'no_content', url: href, title: document.title || ''}; }
    return {
      status: 'ok',
      url: href,
      title: document.title || '',
      content: text
    };
  } catch (e) {
    return {status: 'error', detail: String(e && e.message || e)};
  }
})()
""".trimIndent()

    // ------------------------------------------------------------- 交互快照 (@eN)

    /**
     * 采集当前页紧凑交互快照（类似 agent-browser `snapshot -i`）。
     *
     * 为可见可交互元素打标 `data-vian-ref="e1"`, `"e2"`...，生成 `@e1 [input type="text"] placeholder="搜索"`
     * 格式的紧凑树，供后续 [clickRef] / [fillRef] / [selectOption] / [pressKey] 精准操作。
     */
    fun snapshot(
        interactiveOnly: Boolean = true,
        viewportOnly: Boolean = true,
        includeUrls: Boolean = true,
        rootSelector: String? = null,
        maxNodes: Int = 120,
    ): String {
        val rootSel = rootSelector?.takeIf { it.isNotBlank() }?.let { jsString(it) } ?: "null"
        val safeMax = maxNodes.coerceIn(1, 500)
        return """
(function(){
  try {
    var href = location.href || '';
    if (href.indexOf('chrome-error://') === 0 || href.indexOf('chrome://') === 0) {
      return {status: 'error', detail: '页面加载失败，当前是浏览器的错误页', url: href};
    }
    if (!document.body) {
      return {status: 'loading', detail: '页面尚未渲染出内容'};
    }
    var rootSel = $rootSel;
    var root = rootSel ? document.querySelector(rootSel) : document.body;
    if (!root) {
      return {status: 'error', detail: '未找到指定快照范围元素', url: href};
    }
    var oldRefs = document.querySelectorAll('[data-vian-ref]');
    for (var r = 0; r < oldRefs.length; r++) {
      oldRefs[r].removeAttribute('data-vian-ref');
    }
    var interactiveSel = 'a[href],button,input,textarea,select,summary,[role="button"],[role="link"],[role="textbox"],[role="combobox"],[role="checkbox"],[role="radio"],[role="tab"],[role="menuitem"],[role="switch"],[role="searchbox"],[onclick],[contenteditable="true"],[contenteditable=""]';
    var interactiveOnly = $interactiveOnly;
    var viewportOnly = $viewportOnly;
    var includeUrls = $includeUrls;
    var maxNodes = $safeMax;
    var querySel = interactiveOnly ? interactiveSel : ('h1,h2,h3,h4,p,label,' + interactiveSel);
    var nodes = root.querySelectorAll(querySel);
    var vw = window.innerWidth || (document.documentElement && document.documentElement.clientWidth) || 1920;
    var vh = window.innerHeight || (document.documentElement && document.documentElement.clientHeight) || 1080;

    function normText(s, limit) {
      if (!s) return '';
      var out = String(s).replace(/\s+/g, ' ').trim();
      return out.length > limit ? out.slice(0, limit) : out;
    }
    function escQuote(s) {
      return String(s).replace(/"/g, '\\"');
    }
    function isInteractive(el) {
      var tag = (el.tagName || '').toLowerCase();
      if (tag === 'a') return el.hasAttribute('href');
      if (tag === 'button' || tag === 'input' || tag === 'textarea' || tag === 'select' || tag === 'summary') return true;
      var role = (el.getAttribute('role') || '').toLowerCase();
      if (role === 'button' || role === 'link' || role === 'textbox' || role === 'combobox' ||
          role === 'checkbox' || role === 'radio' || role === 'tab' || role === 'menuitem' ||
          role === 'switch' || role === 'searchbox') return true;
      if (el.hasAttribute('onclick')) return true;
      var ce = el.getAttribute('contenteditable');
      return ce === '' || ce === 'true';
    }
    function isVisible(el) {
      var tag = (el.tagName || '').toLowerCase();
      if (tag === 'input' && (el.getAttribute('type') || '').toLowerCase() === 'hidden') return false;
      var st = window.getComputedStyle ? window.getComputedStyle(el) : null;
      if (st) {
        if (st.display === 'none' || st.visibility === 'hidden' || parseFloat(st.opacity) === 0) return false;
      }
      var rect = el.getBoundingClientRect ? el.getBoundingClientRect() : null;
      if (!rect || rect.width < 1 || rect.height < 1) return false;
      if (viewportOnly) {
        if (rect.bottom < 0 || rect.top > vh || rect.right < 0 || rect.left > vw) return false;
      }
      return true;
    }

    var lines = [];
    var refCounter = 0;
    var truncated = false;
    for (var i = 0; i < nodes.length; i++) {
      var el = nodes[i];
      if (!isVisible(el)) continue;
      var interactive = isInteractive(el);
      if (interactiveOnly && !interactive) continue;

      var tag = (el.tagName || '').toLowerCase();
      var role = (el.getAttribute('role') || '').toLowerCase();
      var type = (tag === 'input') ? ((el.getAttribute('type') || 'text').toLowerCase()) : '';
      var label = normText(
        el.getAttribute('aria-label') ||
        (tag === 'input' ? (el.value && (type === 'submit' || type === 'button') ? el.value : '') : el.innerText) ||
        el.getAttribute('title') ||
        el.getAttribute('alt') ||
        '',
        80
      );
      if (!interactive && !label) continue;

      if (lines.length >= maxNodes) {
        truncated = true;
        break;
      }

      var parts = [];
      if (interactive) {
        refCounter++;
        var refId = 'e' + refCounter;
        el.setAttribute('data-vian-ref', refId);
        parts.push('@' + refId);
      }

      var descriptor = tag;
      if (tag === 'input' && type) {
        descriptor = 'input type="' + escQuote(type) + '"';
      } else if ((tag === 'div' || tag === 'span') && role) {
        descriptor = role;
      } else if (role && role !== tag) {
        descriptor = tag + ' role="' + escQuote(role) + '"';
      }
      parts.push('[' + descriptor + ']');

      if (label) {
        parts.push('"' + escQuote(label) + '"');
      }
      if (tag === 'input' || tag === 'textarea') {
        var ph = normText(el.getAttribute('placeholder'), 60);
        if (ph) parts.push('placeholder="' + escQuote(ph) + '"');
        if (type === 'checkbox' || type === 'radio') {
          if (el.checked) parts.push('checked');
        } else if (type === 'password') {
          if (el.value) parts.push('value="***"');
        } else if (type !== 'submit' && type !== 'button') {
          var val = normText(el.value, 60);
          if (val) parts.push('value="' + escQuote(val) + '"');
        }
      } else if (tag === 'select') {
        var selOpt = (el.options && el.selectedIndex >= 0) ? el.options[el.selectedIndex] : null;
        if (selOpt) {
          var optText = normText(selOpt.text, 60);
          if (optText) parts.push('value="' + escQuote(optText) + '"');
        }
      }
      if (el.disabled) parts.push('disabled');
      if (includeUrls && tag === 'a') {
        var linkHref = normText(el.href || el.getAttribute('href') || '', 120);
        if (linkHref && linkHref.toLowerCase().indexOf('javascript:') !== 0) {
          parts.push('href="' + escQuote(linkHref) + '"');
        }
      }

      lines.push(parts.join(' '));
    }

    return {
      status: 'ok',
      url: href,
      title: document.title || '',
      tree: lines.join('\n'),
      nodeCount: lines.length,
      truncated: truncated
    };
  } catch (e) {
    return {status: 'error', detail: String(e && e.message || e)};
  }
})()
""".trimIndent()
    }

    // ------------------------------------------------------------------ 点击

    /**
     * 点元素（旧签名保持兼容）。
     */
    fun click(selector: String?, text: String?): String {
        val sel = selector?.takeIf { it.isNotBlank() }?.let { jsString(it) } ?: "null"
        val txt = text?.takeIf { it.isNotBlank() }?.let { jsString(it) } ?: "null"
        return """
(function(){
  try {
    var el = null;
    var sel = $sel;
    var txt = $txt;
    if (sel) { el = document.querySelector(sel); }
    if (!el && txt) {
      var nodes = document.querySelectorAll('a,button,[role="button"],[role="link"],input[type="submit"],input[type="button"],summary');
      for (var i = 0; i < nodes.length; i++) {
        var n = nodes[i];
        if (n.disabled) continue;
        var label = (n.innerText || n.value || n.getAttribute('aria-label') || n.title || '').trim();
        if (label === txt || label.indexOf(txt) >= 0) { el = n; break; }
      }
    }
    if (!el) { return {status: 'not_found'}; }
    el.scrollIntoView({block: 'center', inline: 'nearest'});
    var label = (el.innerText || el.value || el.getAttribute('aria-label') || '').trim().slice(0, 120);
    el.click();
    return {status: 'ok', tag: el.tagName, label: label};
  } catch (e) {
    return {status: 'error', detail: String(e && e.message || e)};
  }
})()
""".trimIndent()
    }

    /**
     * 支持 `@eN` 引用的点击脚本（按 `ref` → `selector` → `text` 顺序查找）。
     */
    fun clickRef(ref: String?, selector: String?, text: String?): String {
        val refJs = normalizeRef(ref)?.let { jsString(it) } ?: "null"
        val selJs = selector?.takeIf { it.isNotBlank() }?.let { jsString(it) } ?: "null"
        val txtJs = text?.takeIf { it.isNotBlank() }?.let { jsString(it) } ?: "null"
        return """
(function(){
  try {
    var refId = $refJs;
    var sel = $selJs;
    var txt = $txtJs;
    var el = null;
    if (refId) {
      var tagged = document.querySelectorAll('[data-vian-ref]');
      for (var r = 0; r < tagged.length; r++) {
        if (tagged[r].getAttribute('data-vian-ref') === refId) { el = tagged[r]; break; }
      }
    }
    if (!el && sel) { el = document.querySelector(sel); }
    if (!el && txt) {
      var nodes = document.querySelectorAll('a,button,[role="button"],[role="link"],[role="tab"],[role="menuitem"],input[type="submit"],input[type="button"],summary');
      for (var i = 0; i < nodes.length; i++) {
        var n = nodes[i];
        if (n.disabled) continue;
        var lbl = (n.innerText || n.value || n.getAttribute('aria-label') || n.title || '').trim();
        if (lbl === txt || lbl.indexOf(txt) >= 0) { el = n; break; }
      }
    }
    if (!el) { return {status: 'not_found'}; }
    el.scrollIntoView({block: 'center', inline: 'nearest'});
    if (el.focus) { el.focus(); }
    var label = (el.innerText || el.value || el.getAttribute('aria-label') || '').trim().slice(0, 120);
    el.click();
    return {status: 'ok', tag: el.tagName, label: label};
  } catch (e) {
    return {status: 'error', detail: String(e && e.message || e)};
  }
})()
""".trimIndent()
    }

    // ------------------------------------------------------------------ 填写

    /**
     * 填表单（旧签名保持兼容）。
     *
     * 使用原生原型 setter 再派发 `input`/`change`，确保 React/Vue 受控组件感知变更。
     */
    fun fill(selector: String?, text: String, label: String?): String {
        val sel = selector?.takeIf { it.isNotBlank() }?.let { jsString(it) } ?: "null"
        val value = jsString(text)
        val lbl = label?.takeIf { it.isNotBlank() }?.let { jsString(it) } ?: "null"
        return """
(function(){
  try {
    var sel = $sel;
    var txt = $value;
    var lbl = $lbl;
    var el = null;
    if (sel) { el = document.querySelector(sel); }
    if (!el && lbl) {
      var nodes = document.querySelectorAll('input,textarea,select');
      for (var i = 0; i < nodes.length; i++) {
        var n = nodes[i];
        var name = (n.getAttribute('name') || n.getAttribute('aria-label') || n.getAttribute('placeholder') || '').toLowerCase();
        if (name.indexOf(lbl.toLowerCase()) >= 0) { el = n; break; }
      }
    }
    if (!el) { return {status: 'not_found'}; }
    if (el.disabled || el.readOnly) { return {status: 'error', detail: '目标不可编辑'}; }
    var proto = (el.tagName === 'TEXTAREA') ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
    var desc = Object.getOwnPropertyDescriptor(proto, 'value');
    if (desc && desc.set) { desc.set.call(el, txt); } else { el.value = txt; }
    el.dispatchEvent(new Event('input', {bubbles: true}));
    el.dispatchEvent(new Event('change', {bubbles: true}));
    el.focus();
    return {status: 'ok', tag: el.tagName};
  } catch (e) {
    return {status: 'error', detail: String(e && e.message || e)};
  }
})()
""".trimIndent()
    }

    /**
     * 支持 `@eN` 引用的填表脚本（按 `ref` → `selector` → `label` 查找，兼容 input/textarea/contenteditable）。
     */
    fun fillRef(ref: String?, selector: String?, text: String, label: String?): String {
        val refJs = normalizeRef(ref)?.let { jsString(it) } ?: "null"
        val selJs = selector?.takeIf { it.isNotBlank() }?.let { jsString(it) } ?: "null"
        val valJs = jsString(text)
        val lblJs = label?.takeIf { it.isNotBlank() }?.let { jsString(it) } ?: "null"
        return """
(function(){
  try {
    var refId = $refJs;
    var sel = $selJs;
    var txt = $valJs;
    var lbl = $lblJs;
    var el = null;
    if (refId) {
      var tagged = document.querySelectorAll('[data-vian-ref]');
      for (var r = 0; r < tagged.length; r++) {
        if (tagged[r].getAttribute('data-vian-ref') === refId) { el = tagged[r]; break; }
      }
    }
    if (!el && sel) { el = document.querySelector(sel); }
    if (!el && lbl) {
      var lowerLbl = lbl.toLowerCase();
      var nodes = document.querySelectorAll('input,textarea,[contenteditable="true"],[contenteditable=""]');
      for (var i = 0; i < nodes.length; i++) {
        var n = nodes[i];
        var hint = (n.getAttribute('name') || n.getAttribute('aria-label') || n.getAttribute('placeholder') || n.getAttribute('title') || '').toLowerCase();
        if (hint.indexOf(lowerLbl) >= 0) { el = n; break; }
      }
    }
    if (!el) { return {status: 'not_found'}; }
    if (el.disabled || el.readOnly) { return {status: 'error', detail: '目标不可编辑'}; }
    el.scrollIntoView({block: 'center', inline: 'nearest'});
    var ce = el.getAttribute('contenteditable');
    if (ce === '' || ce === 'true') {
      el.innerText = txt;
      el.dispatchEvent(new Event('input', {bubbles: true}));
      if (el.focus) { el.focus(); }
      return {status: 'ok', tag: el.tagName};
    }
    var proto = (el.tagName === 'TEXTAREA') ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
    var desc = Object.getOwnPropertyDescriptor(proto, 'value');
    if (desc && desc.set) { desc.set.call(el, txt); } else { el.value = txt; }
    el.dispatchEvent(new Event('input', {bubbles: true}));
    el.dispatchEvent(new Event('change', {bubbles: true}));
    if (el.focus) { el.focus(); }
    return {status: 'ok', tag: el.tagName};
  } catch (e) {
    return {status: 'error', detail: String(e && e.message || e)};
  }
})()
""".trimIndent()
    }

    // -------------------------------------------------------------- 下拉选择

    /** 选择 `<select>` 下拉框选项（按 option.value 或可见文本匹配）。 */
    fun selectOption(ref: String?, selector: String?, valueOrLabel: String): String {
        val refJs = normalizeRef(ref)?.let { jsString(it) } ?: "null"
        val selJs = selector?.takeIf { it.isNotBlank() }?.let { jsString(it) } ?: "null"
        val targetJs = jsString(valueOrLabel)
        return """
(function(){
  try {
    var refId = $refJs;
    var sel = $selJs;
    var target = $targetJs;
    var el = null;
    if (refId) {
      var tagged = document.querySelectorAll('[data-vian-ref]');
      for (var r = 0; r < tagged.length; r++) {
        if (tagged[r].getAttribute('data-vian-ref') === refId) { el = tagged[r]; break; }
      }
    }
    if (!el && sel) { el = document.querySelector(sel); }
    if (!el) { return {status: 'not_found'}; }
    if (el.tagName !== 'SELECT') { return {status: 'error', detail: '目标不是下拉选择框'}; }
    var matchedIdx = -1;
    var options = el.options || [];
    for (var i = 0; i < options.length; i++) {
      var o = options[i];
      if (o.value === target || (o.text || '').trim() === target) { matchedIdx = i; break; }
    }
    if (matchedIdx < 0) {
      for (var j = 0; j < options.length; j++) {
        if ((options[j].text || '').indexOf(target) >= 0) { matchedIdx = j; break; }
      }
    }
    if (matchedIdx < 0) { return {status: 'not_found', detail: '未找到匹配选项'}; }
    el.selectedIndex = matchedIdx;
    el.value = options[matchedIdx].value;
    el.dispatchEvent(new Event('input', {bubbles: true}));
    el.dispatchEvent(new Event('change', {bubbles: true}));
    return {status: 'ok', tag: el.tagName, label: (options[matchedIdx].text || '').trim().slice(0, 120)};
  } catch (e) {
    return {status: 'error', detail: String(e && e.message || e)};
  }
})()
""".trimIndent()
    }

    // -------------------------------------------------------------- 按键模拟

    /** 向指定元素或当前焦点元素派发按键事件；按 Enter 时自动尝试提交所在表单。 */
    fun pressKey(key: String, ref: String? = null, selector: String? = null): String {
        val keyJs = jsString(key)
        val refJs = normalizeRef(ref)?.let { jsString(it) } ?: "null"
        val selJs = selector?.takeIf { it.isNotBlank() }?.let { jsString(it) } ?: "null"
        return """
(function(){
  try {
    var keyName = $keyJs;
    var refId = $refJs;
    var sel = $selJs;
    var el = null;
    if (refId) {
      var tagged = document.querySelectorAll('[data-vian-ref]');
      for (var r = 0; r < tagged.length; r++) {
        if (tagged[r].getAttribute('data-vian-ref') === refId) { el = tagged[r]; break; }
      }
      if (!el) { return {status: 'not_found'}; }
    } else if (sel) {
      el = document.querySelector(sel);
      if (!el) { return {status: 'not_found'}; }
    } else {
      el = document.activeElement || document.body;
    }
    if (!el) { return {status: 'not_found'}; }
    if (el.focus) { el.focus(); }
    var codeMap = {
      'Enter': 13, 'Tab': 9, 'Escape': 27, 'Backspace': 8,
      'ArrowUp': 38, 'ArrowDown': 40, 'ArrowLeft': 37, 'ArrowRight': 39, ' ': 32, 'Space': 32
    };
    var kc = codeMap[keyName] || (keyName.length === 1 ? keyName.charCodeAt(0) : 0);
    var opts = {key: keyName, code: keyName, keyCode: kc, which: kc, bubbles: true, cancelable: true};
    var downEvent = new KeyboardEvent('keydown', opts);
    var notCanceled = el.dispatchEvent(downEvent);
    el.dispatchEvent(new KeyboardEvent('keypress', opts));
    el.dispatchEvent(new KeyboardEvent('keyup', opts));
    if (keyName === 'Enter' && notCanceled && el.form) {
      if (typeof el.form.requestSubmit === 'function') {
        el.form.requestSubmit();
      } else {
        el.form.submit();
      }
    }
    return {status: 'ok', tag: el.tagName, label: keyName};
  } catch (e) {
    return {status: 'error', detail: String(e && e.message || e)};
  }
})()
""".trimIndent()
    }

    // ------------------------------------------------------------------ 滚动

    /**
     * 滚动到指定元素或绝对坐标（即时滚动，避免平滑滚动异步未到位）。
     */
    fun scroll(selector: String?, toY: Int?): String {
        val sel = selector?.takeIf { it.isNotBlank() }?.let { jsString(it) } ?: "null"
        val y = toY ?: 0
        return """
(function(){
  try {
    var sel = $sel;
    if (sel) {
      var el = document.querySelector(sel);
      if (!el) { return {status: 'not_found'}; }
      el.scrollIntoView({block: 'center', inline: 'nearest'});
      return {status: 'ok', y: Math.round(window.scrollY)};
    }
    window.scrollTo({top: $y, behavior: 'auto'});
    return {status: 'ok', y: Math.round(window.scrollY)};
  } catch (e) {
    return {status: 'error', detail: String(e && e.message || e)};
  }
})()
""".trimIndent()
    }

    /** 按方向滚动页面：`up` / `down` / `left` / `right` / `top` / `bottom`。 */
    fun scrollDirection(direction: String, amountPx: Int = 600): String {
        val dirJs = jsString(direction.trim().lowercase())
        val amt = amountPx.coerceIn(50, 10_000)
        return """
(function(){
  try {
    var dir = $dirJs;
    var amt = $amt;
    if (dir === 'top') {
      window.scrollTo({top: 0, behavior: 'auto'});
    } else if (dir === 'bottom') {
      var maxH = Math.max(
        document.body ? document.body.scrollHeight : 0,
        document.documentElement ? document.documentElement.scrollHeight : 0
      );
      window.scrollTo({top: maxH, behavior: 'auto'});
    } else if (dir === 'up') {
      window.scrollBy({top: -amt, left: 0, behavior: 'auto'});
    } else if (dir === 'down') {
      window.scrollBy({top: amt, left: 0, behavior: 'auto'});
    } else if (dir === 'left') {
      window.scrollBy({top: 0, left: -amt, behavior: 'auto'});
    } else if (dir === 'right') {
      window.scrollBy({top: 0, left: amt, behavior: 'auto'});
    } else {
      return {status: 'error', detail: '不支持的滚动方向：' + dir};
    }
    return {status: 'ok', y: Math.round(window.scrollY), label: dir};
  } catch (e) {
    return {status: 'error', detail: String(e && e.message || e)};
  }
})()
""".trimIndent()
    }

    // ------------------------------------------------------------------ 等待

    /** 探测选择器是否命中（非阻塞，由宿主轮询）。 */
    fun waitFor(selector: String): String {
        val sel = jsString(selector)
        return """
(function(){
  try {
    var el = document.querySelector($sel);
    return {status: el ? 'ok' : 'not_found', found: !!el};
  } catch (e) {
    return {status: 'error', detail: String(e && e.message || e)};
  }
})()
""".trimIndent()
    }

    /** 探测页面正文中是否已出现指定文本（非阻塞，由宿主轮询）。 */
    fun waitForText(text: String): String {
        val txtJs = jsString(text)
        return """
(function(){
  try {
    var target = $txtJs;
    var body = document.body;
    var content = body ? (body.innerText || body.textContent || '') : '';
    var found = target.length > 0 && content.indexOf(target) >= 0;
    return {status: found ? 'ok' : 'not_found', found: found};
  } catch (e) {
    return {status: 'error', detail: String(e && e.message || e)};
  }
})()
""".trimIndent()
    }

    /** 探测当前页面 URL 是否包含指定片段（非阻塞，由宿主轮询）。 */
    fun waitForUrlContains(fragment: String): String {
        val fragJs = jsString(fragment)
        return """
(function(){
  try {
    var frag = $fragJs;
    var href = location.href || '';
    var found = frag.length > 0 && href.indexOf(frag) >= 0;
    return {status: found ? 'ok' : 'not_found', found: found};
  } catch (e) {
    return {status: 'error', detail: String(e && e.message || e)};
  }
})()
""".trimIndent()
    }

    // -------------------------------------------------------------- 结果解析

    /** 解析 `browser_read` 的返回，支持按 [maxChars] 截断。 */
    fun parseRead(raw: String, maxChars: Int = MAX_CONTENT_CHARS): ReadResult {
        val text = raw.trim()
        if (text.isEmpty() || text == "null") {
            return ReadResult.Loading("页面尚未就绪，稍后重试")
        }
        val obj = parseObject(text) ?: return ReadResult.Failed("页面返回的不是可解析的结果")
        val status = obj.string(Keys.STATUS) ?: return ReadResult.Failed("页面返回缺少 status")
        when (status) {
            Status.OK -> Unit
            Status.LOADING -> return ReadResult.Loading(obj.string(Keys.DETAIL) ?: "页面尚未渲染出内容")
            else -> return ReadResult.Failed(obj.string(Keys.DETAIL) ?: "页面未返回正文（status=$status）")
        }
        val limit = maxChars.coerceAtLeast(1)
        val full = obj.string(Keys.CONTENT).orEmpty()
        val truncated = full.length > limit
        val content = if (truncated) full.substring(0, limit) else full
        return ReadResult.Ok(
            url = obj.string(Keys.URL).orEmpty(),
            title = obj.string(Keys.TITLE).orEmpty(),
            content = content,
            truncated = truncated,
        )
    }

    /** 解析 `browser_snapshot` 的返回。 */
    fun parseSnapshot(raw: String): SnapshotResult {
        val text = raw.trim()
        if (text.isEmpty() || text == "null") {
            return SnapshotResult.Loading("页面尚未就绪，稍后重试")
        }
        val obj = parseObject(text) ?: return SnapshotResult.Failed("页面返回的快照无法解析")
        val status = obj.string(Keys.STATUS) ?: return SnapshotResult.Failed("快照返回缺少 status")
        return when (status) {
            Status.OK -> SnapshotResult.Ok(
                url = obj.string(Keys.URL).orEmpty(),
                title = obj.string(Keys.TITLE).orEmpty(),
                tree = obj.string(Keys.TREE).orEmpty(),
                nodeCount = obj.int(Keys.NODE_COUNT) ?: 0,
                truncated = obj.bool(Keys.TRUNCATED) ?: false,
            )

            Status.LOADING -> SnapshotResult.Loading(obj.string(Keys.DETAIL) ?: "页面尚未渲染出内容")
            else -> SnapshotResult.Failed(obj.string(Keys.DETAIL) ?: "快照采集失败（status=$status）")
        }
    }

    /** 解析 `browser_act` 的返回。 */
    fun parseAct(raw: String): ActResult {
        val text = raw.trim()
        if (text.isEmpty() || text == "null") {
            return ActResult.Failed("页面尚未就绪，脚本没有执行")
        }
        val obj = parseObject(text) ?: return ActResult.Failed("页面返回的不是可解析的结果")
        val status = obj.string(Keys.STATUS) ?: return ActResult.Failed("页面返回缺少 status")
        return when (status) {
            Status.OK -> ActResult.Ok(obj.string(Keys.TAG), obj.string(Keys.LABEL))
            Status.NOT_FOUND -> ActResult.NotFound(obj.string(Keys.DETAIL) ?: "页面里没有匹配的元素")
            else -> ActResult.Failed(obj.string(Keys.DETAIL) ?: "操作失败（status=$status）")
        }
    }

    /** 解析 `waitFor` / `waitForText` / `waitForUrlContains` 的返回——只看命中与否。 */
    fun parseWait(raw: String): Boolean {
        val obj = parseObject(raw) ?: return false
        if (obj.string(Keys.STATUS) != Status.OK) return false
        return obj.bool(Keys.FOUND) ?: (obj.string(Keys.STATUS) == Status.OK)
    }

    private fun normalizeRef(ref: String?): String? {
        val trimmed = ref?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        return trimmed.removePrefix("@").takeIf { it.isNotEmpty() }
    }

    private fun parseObject(raw: String): JsonObject? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        return runCatching {
            Json.parseToJsonElement(text) as? JsonObject
        }.getOrNull()
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull

    private fun JsonObject.bool(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.booleanOrNull

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.intOrNull

    // -------------------------------------------------------------- 字符串转义

    /**
     * 转成 JS 字符串字面量（含引号）。
     */
    fun jsString(value: String): String {
        val sb = StringBuilder(value.length + 2)
        sb.append('"')
        value.forEach { ch ->
            when {
                ch == '\\' -> sb.append("\\\\")
                ch == '"' -> sb.append("\\\"")
                ch == '\n' -> sb.append("\\n")
                ch == '\r' -> sb.append("\\r")
                ch == '\t' -> sb.append("\\t")
                ch.code == 0x2028 -> sb.append("\\u2028")
                ch.code == 0x2029 -> sb.append("\\u2029")
                ch.code < 0x20 -> sb.append("\\u%04x".format(ch.code))
                else -> sb.append(ch)
            }
        }
        sb.append('"')
        return sb.toString()
    }

    /** 读正文的结果。 */
    sealed interface ReadResult {
        data class Ok(
            val url: String,
            val title: String,
            val content: String,
            val truncated: Boolean,
        ) : ReadResult

        /** 页面还在渲染，稍后重试。 */
        data class Loading(val reason: String) : ReadResult

        data class Failed(val reason: String) : ReadResult
    }

    /** 交互快照的结果。 */
    sealed interface SnapshotResult {
        data class Ok(
            val url: String,
            val title: String,
            val tree: String,
            val nodeCount: Int,
            val truncated: Boolean,
        ) : SnapshotResult

        data class Loading(val reason: String) : SnapshotResult

        data class Failed(val reason: String) : SnapshotResult
    }

    /** 操作结果。 */
    sealed interface ActResult {
        data class Ok(val tag: String?, val label: String?) : ActResult
        data class NotFound(val reason: String) : ActResult
        data class Failed(val reason: String) : ActResult
    }
}
