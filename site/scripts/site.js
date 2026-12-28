"use strict";

document.documentElement.classList.add("js");

const reducedMotion = window.matchMedia("(prefers-reduced-motion: reduce)");

/* ---------- Header, scroll progress ---------- */
const header = document.querySelector("[data-header]");
const progressBar = document.querySelector(".scroll-progress span");
let scrollTicking = false;

function updateScrollUi() {
  const scrollTop = window.scrollY || document.documentElement.scrollTop;
  const max = Math.max(1, document.documentElement.scrollHeight - window.innerHeight);
  if (progressBar) {
    progressBar.style.transform = `scaleX(${Math.min(1, Math.max(0, scrollTop / max))})`;
  }
  if (header) header.classList.toggle("is-scrolled", scrollTop > 8);
  scrollTicking = false;
}

window.addEventListener("scroll", () => {
  if (scrollTicking) return;
  scrollTicking = true;
  requestAnimationFrame(updateScrollUi);
}, { passive: true });
updateScrollUi();

/* ---------- Mobile navigation ---------- */
const menu = document.querySelector(".menu-toggle");
const navigation = document.getElementById("main-nav");

function closeMenu() {
  if (!menu || !navigation) return;
  menu.setAttribute("aria-expanded", "false");
  menu.setAttribute("aria-label", "打开导航菜单");
  navigation.classList.remove("is-open");
}

if (menu && navigation) {
  menu.addEventListener("click", () => {
    const expanded = menu.getAttribute("aria-expanded") === "true";
    menu.setAttribute("aria-expanded", String(!expanded));
    menu.setAttribute("aria-label", expanded ? "打开导航菜单" : "关闭导航菜单");
    navigation.classList.toggle("is-open", !expanded);
  });
  navigation.addEventListener("click", event => {
    if (event.target.closest("a")) closeMenu();
  });
  document.addEventListener("keydown", event => {
    if (event.key === "Escape" && menu.getAttribute("aria-expanded") === "true") {
      closeMenu();
      menu.focus();
    }
  });
  const desktop = window.matchMedia("(min-width: 961px)");
  desktop.addEventListener("change", event => { if (event.matches) closeMenu(); });
}

/* ---------- Experience scene tabs ---------- */
const scenes = {
  home: {
    title: "上车第一眼，就知道一切就绪。",
    description: "居中的品牌问候、打开对话与语音入口，以及驾驶模式、网络和电量三枚实时状态胶囊。设备明细不再占据首页，需要时再进入工程师诊断查看。",
    image: "home.png",
    icon: "i-home",
    label: "首页",
    caption: "首页 · 真车实拍（已裁去系统栏）",
    alt: "AOS-Agent 首页真车界面：左侧四个导航入口，中间问候与打开对话，底部显示驾驶模式、网络和电量状态",
    linkLabel: "了解设备条件",
    link: "https://github.com/Chelase/aos-agent#车型适配与已知限制",
  },
  chat: {
    title: "一句话开始，模型与工具都在场。",
    description: "使用自己配置的 OpenAI 兼容模型进行对话，查看工具调用的过程与结果；也可以接入远端 MCP 来源，按需扩展 Agent 的工具。",
    image: "chat.png",
    icon: "i-chat",
    label: "对话",
    caption: "对话 · 真车实拍（已裁去系统栏）",
    alt: "AOS-Agent 对话页真车界面：消息区、快捷提问与底部输入栏",
    linkLabel: "配置模型服务",
    link: "https://github.com/Chelase/aos-agent#配置模型服务",
  },
  browser: {
    title: "搜索、打开、接管，都在同一块屏。",
    description: "必应中国默认搜索，支持百度、搜狗、Google 与 DuckDuckGo；多标签页可在人与 Agent 之间协作交接，放行 HTTP 与局域网访问。",
    image: "browser.png",
    icon: "i-world",
    label: "浏览器",
    caption: "浏览器 · 真车实拍（已裁去系统栏）",
    alt: "AOS-Agent 浏览器真车界面：顶部标签栏与地址栏，下方为起始页与快捷入口",
    linkLabel: "了解浏览器能力",
    link: "https://github.com/Chelase/aos-agent#已有功能",
  },
  settings: {
    title: "模型、工具、语音与通用，分成四段。",
    description: "模型服务、MCP 工具来源、语音与通用各自成段；主题、语言、版本与工程师诊断入口收在通用里，设置一次就绪。",
    image: "settings.png",
    icon: "i-settings",
    label: "设置",
    caption: "设置 · 通用分区真车实拍（已裁去系统栏）",
    alt: "AOS-Agent 设置页通用分区真车界面：日间与夜间主题、中文与 English、版本号与工程师模式入口",
    linkLabel: "查看安装说明",
    link: "https://github.com/Chelase/aos-agent#安装与首次使用",
  },
};

const tabs = [...document.querySelectorAll("[data-scene]")];
const scenePanel = document.getElementById("scene-panel");
const sceneShell = document.querySelector(".scene-shell");

function selectScene(tab, moveFocus = false) {
  const key = tab.dataset.scene;
  const scene = scenes[key];
  if (!scene) return;
  for (const item of tabs) {
    const active = item === tab;
    item.setAttribute("aria-selected", String(active));
    item.tabIndex = active ? 0 : -1;
  }
  if (scenePanel) scenePanel.setAttribute("aria-labelledby", tab.id);
  const setText = (id, text) => {
    const node = document.getElementById(id);
    if (node) node.textContent = text;
  };
  setText("scene-label", scene.label);
  setText("scene-title", scene.title);
  setText("scene-description", scene.description);
  setText("scene-link-label", scene.linkLabel);
  setText("scene-window-label", scene.label);
  const link = document.getElementById("scene-link");
  if (link) link.href = scene.link;
  const icon = document.getElementById("scene-icon");
  if (icon) icon.className = `icon scene-icon ${scene.icon}`;

  const image = document.getElementById("scene-image");
  const zoom = document.getElementById("scene-zoom");
  if (image) {
    if (sceneShell && !reducedMotion.matches) {
      sceneShell.classList.add("is-swapping");
      window.setTimeout(() => sceneShell.classList.remove("is-swapping"), 160);
    }
    image.src = `./assets/screens/${scene.image}`;
    image.alt = scene.alt;
  }
  if (zoom) {
    zoom.dataset.zoom = `./assets/screens/${scene.image}`;
    zoom.dataset.caption = scene.caption;
    zoom.setAttribute("aria-label", `放大查看${scene.label}截图`);
  }
  setText("scene-caption", scene.caption);
  if (moveFocus) tab.focus({ preventScroll: true });
}

for (const [index, tab] of tabs.entries()) {
  tab.addEventListener("click", () => selectScene(tab));
  tab.addEventListener("keydown", event => {
    let next = index;
    if (event.key === "ArrowRight" || event.key === "ArrowDown") next = (index + 1) % tabs.length;
    else if (event.key === "ArrowLeft" || event.key === "ArrowUp") next = (index - 1 + tabs.length) % tabs.length;
    else if (event.key === "Home") next = 0;
    else if (event.key === "End") next = tabs.length - 1;
    else return;
    event.preventDefault();
    selectScene(tabs[next], true);
  });
}

/* ---------- Scroll reveal ---------- */
const revealNodes = [...document.querySelectorAll("[data-reveal]")];
if ("IntersectionObserver" in window && !reducedMotion.matches) {
  const observer = new IntersectionObserver((entries, obs) => {
    for (const entry of entries) {
      if (!entry.isIntersecting) continue;
      entry.target.classList.add("is-visible");
      obs.unobserve(entry.target);
    }
  }, { rootMargin: "0px 0px -8% 0px", threshold: 0.08 });
  for (const node of revealNodes) observer.observe(node);
} else {
  for (const node of revealNodes) node.classList.add("is-visible");
}

/* ---------- Parallax + tilt ---------- */
const parallaxNodes = [...document.querySelectorAll("[data-parallax]")];
const tiltNode = document.querySelector("[data-tilt]");
const tiltState = { rx: 0, ry: 0 };

function applyTransforms() {
  const vh = window.innerHeight;
  for (const node of parallaxNodes) {
    const factor = parseFloat(node.dataset.parallax || "0");
    const rect = node.getBoundingClientRect();
    const center = rect.top + rect.height / 2;
    const offset = Math.max(-220, Math.min(220, (center - vh / 2) * factor));
    let transform = `translate3d(0, ${offset.toFixed(2)}px, 0)`;
    if (node === tiltNode && (tiltState.rx || tiltState.ry)) {
      transform = `perspective(1400px) translate3d(0, ${offset.toFixed(2)}px, 0) rotateX(${tiltState.rx.toFixed(2)}deg) rotateY(${tiltState.ry.toFixed(2)}deg)`;
    }
    node.style.transform = transform;
  }
}

if (!reducedMotion.matches && parallaxNodes.length) {
  let ticking = false;
  const onScroll = () => {
    if (ticking) return;
    ticking = true;
    requestAnimationFrame(() => {
      applyTransforms();
      ticking = false;
    });
  };
  window.addEventListener("scroll", onScroll, { passive: true });
  window.addEventListener("resize", onScroll);
  applyTransforms();

  if (tiltNode && window.matchMedia("(hover: hover) and (pointer: fine)").matches) {
    const stage = tiltNode.closest(".hero-stage") || tiltNode;
    stage.addEventListener("pointermove", event => {
      const rect = stage.getBoundingClientRect();
      const x = (event.clientX - rect.left) / rect.width - 0.5;
      const y = (event.clientY - rect.top) / rect.height - 0.5;
      tiltState.ry = Math.max(-4, Math.min(4, x * 7));
      tiltState.rx = Math.max(-4, Math.min(4, -y * 7));
      applyTransforms();
    });
    stage.addEventListener("pointerleave", () => {
      tiltState.rx = 0;
      tiltState.ry = 0;
      applyTransforms();
    });
  }
}

reducedMotion.addEventListener("change", event => {
  if (!event.matches) return;
  for (const node of parallaxNodes) node.style.transform = "";
  for (const node of revealNodes) node.classList.add("is-visible");
});

/* ---------- Screenshot dialog ---------- */
const dialog = document.querySelector(".image-dialog");
let dialogOpener;
if (dialog && typeof dialog.showModal === "function") {
  document.addEventListener("click", event => {
    const button = event.target.closest("[data-zoom]");
    if (!button) return;
    dialogOpener = button;
    const image = dialog.querySelector("img");
    image.src = button.dataset.zoom;
    image.alt = button.dataset.caption || "";
    dialog.querySelector("figcaption").textContent = button.dataset.caption || "";
    dialog.showModal();
  });
  dialog.querySelector(".dialog-close").addEventListener("click", () => dialog.close());
  dialog.addEventListener("click", event => { if (event.target === dialog) dialog.close(); });
  dialog.addEventListener("close", () => { dialogOpener?.focus({ preventScroll: true }); });
}
