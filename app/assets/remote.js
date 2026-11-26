"use strict";

const native = window.Wizardry;
const byId = (id) => document.getElementById(id);
const handset = document.querySelector(".handset");
const notice = byId("notice");
const irStatus = byId("ir-status");
const wheel = byId("wheel");
const wheelTread = byId("wheel-tread");
const reducedMotion = window.matchMedia("(prefers-reduced-motion: reduce)");
const TREAD_PERIOD = 8; // Matches one ridge in the wheel's CSS gradient.
const directionButtons = new Map(
  Array.from(handset.querySelectorAll(".direction"), (button) => [button.dataset.key, button]),
);
let noticeTimer;
let signalTimer;
let directionTimer;
let highlightedDirection;
let heldKey;
let wheelContact;
let treadOffset = 0;
let treadAnimation;
const icons = {
  power: "M12 2.8v8M6.5 6.2a7.8 7.8 0 1 0 11 0",
  stb: "M3 11h18v7H3zM7 14.5h.1M10 14.5h.1M12 8V3m-2.5 2.5 2.5-2.5 2.5 2.5",
  mute: "M4 9h4l4-4v14l-4-4H4zM16 9l5 6m0-6-5 6",
  mic: "M12 3a3 3 0 0 0-3 3v5a3 3 0 0 0 6 0V6a3 3 0 0 0-3-3ZM6 10v1a6 6 0 0 0 12 0v-1m-6 7v4m-3 0h6",
  home: "m3 11 9-8 9 8m-2-2v11h-5v-6h-4v6H5V9",
  settings: "M9.5 5 10 3h4l.5 2 1.7 1 2.1-.6 2 3.4-1.5 1.5v2l1.5 1.5-2 3.4-2.1-.5-1.7 1-.5 2.3h-4l-.5-2.3-1.7-1-2.1.5-2-3.4 1.5-1.5v-2L3.7 8.8l2-3.4 2.1.6 1.7-1ZM12 8.5a3 3 0 1 0 0 6 3 3 0 0 0 0-6Z",
  up: "m6 15 6-6 6 6",
  down: "m6 9 6 6 6-6",
  left: "m15 6-6 6 6 6",
  right: "m9 6 6 6-6 6",
  back: "M4 10h10a4 4 0 0 1 0 8h-3M8 6l-4 4 4 4",
  input: "M11 4h9v16h-9M3 12h12m-4-4 4 4-4 4",
  play: "m8 5 11 7-11 7z",
  pause: "M9 5v14m6-14v14",
};

for (const canvas of document.querySelectorAll("canvas[data-icon]")) {
  const dimension = 24 * Math.max(2, Math.ceil(window.devicePixelRatio || 1));
  canvas.width = dimension;
  canvas.height = dimension;
  const context = canvas.getContext("2d");
  context.scale(dimension / 24, dimension / 24);
  context.strokeStyle = getComputedStyle(canvas).color;
  context.lineWidth = 1.65;
  context.lineCap = "round";
  context.lineJoin = "round";
  const path = new Path2D(icons[canvas.dataset.icon]);
  if (canvas.dataset.icon === "play") {
    context.fillStyle = context.strokeStyle;
    context.fill(path);
  }
  context.stroke(path);
}

function tell(message) {
  clearTimeout(noticeTimer);
  notice.textContent = message;
  noticeTimer = setTimeout(() => { notice.textContent = ""; }, 3200);
}

function renderStatus(status) {
  const label = { "IR ready": "IR", "Wi-Fi ready": "Wi-Fi", "Connect TV": "Connect", "Browser preview": "Preview" }[status] || "IR off";
  irStatus.textContent = label;
  irStatus.dataset.status = status;
  irStatus.title = `${status} · Settings`;
  irStatus.setAttribute("aria-label", `Settings and TV connection: ${status}`);
}

function setIrStatus(status) {
  renderStatus(status);
  irStatus.dataset.state = status === "IR ready" ? "ready" : "error";
  window.remoteUi?.refreshButtonStatus?.();
}

function flashDirection(key) {
  const direction = directionButtons.get(key);
  if (!direction) return;
  clearTimeout(directionTimer);
  highlightedDirection?.classList.remove("flash");
  highlightedDirection = direction;
  direction.classList.add("flash");
  directionTimer = setTimeout(() => direction.classList.remove("flash"), 170);
}

function emitIr(key, hold = false) {
  if (!native) {
    tell("Install the Android APK to send infrared commands.");
    return;
  }
  if (irStatus.dataset.state !== "ready") {
    tell(window.remoteUi?.buttonUnavailableMessage?.() || irStatus.textContent);
    return;
  }
  native[hold ? "hold" : "tap"](key);
  native.tick();
  clearTimeout(signalTimer);
  irStatus.classList.add("lit");
  signalTimer = setTimeout(() => irStatus.classList.remove("lit"), 135);
}

function selectWheel() {
  if (wheel.disabled) return;
  if (native?.select) { native.select(); native.tick(); }
  else emitIr("ok");
}

function clearHeld(commitShort = false) {
  if (!heldKey) return;
  const { button, timer, longSent } = heldKey;
  heldKey = undefined;
  clearTimeout(timer);
  button.classList.remove("pressed");
  if (button.hasAttribute("data-hold")) native?.release();
  else if (commitShort && !longSent) emitIr(button.dataset.key);
}

handset.addEventListener("pointerdown", (event) => {
  const button = event.target.closest("button[data-hold], button[data-long]");
  if (!button || button.disabled || !event.isPrimary || event.button !== 0) return;
  clearHeld();
  button.setPointerCapture(event.pointerId);
  button.classList.add("pressed");
  const press = { button, id: event.pointerId, longSent: false };
  heldKey = press;
  if (button.hasAttribute("data-hold")) {
    flashDirection(button.dataset.key);
    emitIr(button.dataset.key, true);
  } else {
    press.timer = setTimeout(() => {
      press.longSent = true;
      emitIr(button.dataset.long);
    }, 530);
  }
});

for (const type of ["pointerup", "pointercancel", "lostpointercapture"]) {
  handset.addEventListener(type, (event) => {
    if (heldKey?.id === event.pointerId) clearHeld(type === "pointerup");
  });
}

handset.addEventListener("contextmenu", (event) => event.preventDefault());
handset.addEventListener("click", (event) => {
  const button = event.target.closest("button");
  if (!button || button.disabled) return;
  if (button.dataset.unavailable) {
    tell(button.dataset.unavailable);
    return;
  }
  const handledByPointer = button === wheel || button.hasAttribute("data-hold") || button.hasAttribute("data-long");
  if (button.dataset.key && (!handledByPointer || event.detail === 0)) {
    flashDirection(button.dataset.key);
    if (button === wheel) selectWheel();
    else emitIr(button.dataset.key);
  }
});

function animateTread(from, to) {
  treadAnimation?.cancel();
  if (from === to || reducedMotion.matches) return;
  treadAnimation = wheelTread.animate(
    [{ transform: `translateY(${from}px)` }, { transform: `translateY(${to}px)` }],
    { duration: 140, easing: "ease-out" },
  );
}

function finishWheelContact() {
  if (!wheelContact) return;
  wheelContact = undefined;
  const nearestRidge = Math.round(treadOffset / TREAD_PERIOD) * TREAD_PERIOD;
  animateTread(treadOffset, nearestRidge);
  treadOffset = 0;
  wheelTread.style.transform = "";
}

function stepWheel(direction) {
  animateTread(0, direction * TREAD_PERIOD);
  sendWheelStep(direction);
}

function sendWheelStep(direction) {
  if (!window.remoteUi?.scrollWheel?.(direction)) emitIr(direction < 0 ? "up" : "down");
}

wheel.addEventListener("pointerdown", (event) => {
  if (wheel.disabled || !event.isPrimary || event.button !== 0) return;
  treadAnimation?.cancel();
  wheel.setPointerCapture(event.pointerId);
  wheelContact = {
    id: event.pointerId, x: event.clientX, y: event.clientY,
    treadY: event.clientY, stepY: event.clientY, dragged: false,
  };
});
wheel.addEventListener("pointermove", (event) => {
  if (wheelContact?.id !== event.pointerId) return;
  const { x, y, stepY, treadY } = wheelContact;
  if (Math.hypot(event.clientX - x, event.clientY - y) >= 9) wheelContact.dragged = true;
  if (wheelContact.dragged && !reducedMotion.matches) {
    treadOffset = (treadOffset + event.clientY - treadY) % TREAD_PERIOD;
    wheelContact.treadY = event.clientY;
    wheelTread.style.transform = `translateY(${treadOffset}px)`;
  }
  const travel = event.clientY - stepY;
  const steps = Math.trunc(travel / 21);
  if (!steps) return;
  wheelContact.stepY += steps * 21;
  for (let index = 0; index < Math.min(Math.abs(steps), 3); index++) sendWheelStep(Math.sign(steps));
});
wheel.addEventListener("pointerup", (event) => {
  if (wheelContact?.id !== event.pointerId) return;
  if (!wheelContact.dragged) selectWheel();
  finishWheelContact();
});
for (const type of ["pointercancel", "lostpointercapture"]) {
  wheel.addEventListener(type, (event) => {
    if (wheelContact?.id === event.pointerId) finishWheelContact();
  });
}
let wheelTick = 0;
wheel.addEventListener("wheel", (event) => {
  if (!event.deltaY) return;
  event.preventDefault();
  if (event.timeStamp - wheelTick < 110 && wheelTick !== 0) return;
  wheelTick = event.timeStamp;
  stepWheel(Math.sign(event.deltaY));
}, { passive: false });
wheel.addEventListener("keydown", (event) => {
  if (event.key !== "ArrowUp" && event.key !== "ArrowDown") return;
  event.preventDefault();
  stepWheel(event.key === "ArrowUp" ? -1 : 1);
});

document.addEventListener("visibilitychange", () => {
  if (document.hidden) {
    clearHeld();
    finishWheelContact();
  }
});
window.remoteUi = { setIrStatus, renderStatus, tell };
if (native) setIrStatus(native.irStatus());
