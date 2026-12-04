"use strict";

(() => {
  const bridge = window.Wizardry;
  const get = (id) => document.getElementById(id);
  const settings = get("settings-panel");
  const pointerPanel = get("pointer-panel");
  const remotePage = get("remote-page");
  const pages = [remotePage, settings, pointerPanel];
  let currentPage = 0;
  let settingsReturnPage = 0;
  let transition;
  let swipe;
  const televisions = get("saved-tv");
  const name = get("tv-name");
  const address = get("tv-address");
  const draft = get("tv-text");
  const touchpad = get("touchpad");
  const scrollpad = get("scrollpad");
  const modeGyro = get("gyro-mode");
  const aim = get("gyro-aim");
  const connect = get("connect-button");
  const disconnect = get("disconnect-button");
  const pairingManager = get("manage-tvs");
  const pairedTvs = get("paired-tvs");
  const editDialog = get("edit-tv-dialog");
  const editAddress = get("edit-tv-address");
  const editError = get("edit-tv-error");
  const editSave = get("edit-tv-save");
  let editingIp;
  const speedInputs = { wheelSpeed: get("wheel-speed"), touchSpeed: get("touch-speed"), gyroSpeed: get("gyro-speed") };
  let state = { televisions: [], selected: "", state: "idle", aiming: false, hasGyro: false, wheelSpeed: 85, touchSpeed: 100, gyroSpeed: 100 };
  let touch;
  let scrolling;
  let frame;
  let dx = 0;
  let dy = 0;
  let scroll = 0;
  let pendingDraft;
  let draftTarget;
  let voiceCloseTimer;
  let remoteInteracting = false;

  function dismissVoice() {
    clearTimeout(voiceCloseTimer);
    if (get("voice-dialog").open) get("voice-dialog").close();
  }

  function updatePageArrows() {
    const connected = ready();
    get("page-arrows").hidden = !connected || currentPage === 1;
    const destination = currentPage === 2 ? "Remote" : "Mouse and keyboard";
    for (const [id, direction] of [["previous-page", "Previous"], ["next-page", "Next"]]) {
      get(id).setAttribute("aria-label", `${direction} page: ${destination}`);
      get(id).title = destination;
    }
  }

  function updateShakeContext() {
    const allowed = currentPage === 0 && !remoteInteracting;
    bridge?.shakeContext?.(allowed && !document.hidden);
  }

  function keyboardOpen(open) {
    get("text-form").hidden = !open;
    pointerPanel.classList.toggle("keyboard-open", open);
    get("focus-keyboard").setAttribute("aria-expanded", String(open));
    get("focus-keyboard").querySelector("[data-keyboard-label]").textContent = open ? "Done typing" : "Type on your TV";
    get("focus-keyboard").querySelector("[data-keyboard-hint]").textContent = open ? "Close the phone keyboard" : "Use your phone’s keyboard";
    if (open) bridge?.aim(false);
    else { draft.blur(); bridge?.hideKeyboard?.(); }
    updateShakeContext();
  }

  function ready() { return state.state === "ready"; }

  function refreshButtonStatus() {
    const wifi = ready() && state.buttonMode === "wifi";
    const hasIr = state.hasIr !== false;
    const actual = bridge?.irStatus?.() || "Browser preview";
    window.remoteUi.renderStatus(wifi ? "Wi-Fi ready" : !hasIr ? "Connect TV" : actual);
    get("ir-status").dataset.state = wifi || hasIr && actual === "IR ready" ? "ready" : !hasIr ? "idle" : "error";
    for (const button of handset.querySelectorAll('button[data-key]')) {
      const unsupported = !hasIr && (!wifi || button.dataset.key === "stb");
      button.disabled = unsupported;
      if (unsupported) {
        button.dataset.unavailable = wifi
          ? "STB power needs an IR blaster; no Wi-Fi mapping is available."
          : "Connect a TV to use this button. This phone has no IR blaster.";
        button.title = button.dataset.unavailable;
      } else if (button.dataset.unavailable) {
        delete button.dataset.unavailable;
        button.removeAttribute("title");
      }
    }
  }

  function showPage(index, direction) {
    if (index === 2 && !ready()) {
      window.remoteUi.tell("Connect to a TV to use mouse & keyboard.");
      return;
    }
    if (index === currentPage) return;
    transition?.();
    const previous = pages[currentPage], next = pages[index];
    direction ??= index === 2 ? 1 : -1;
    currentPage = index;
    remoteInteracting = false;
    updatePageArrows();
    updateShakeContext();
    get("page-deck").dataset.page = ["remote", "settings", "pointer"][index];
    clearHeld();
    bridge?.aim(false);
    bridge?.hideKeyboard?.();
    document.activeElement?.blur();
    resetMotion();
    previous.inert = true;
    next.hidden = false;
    next.inert = false;
    const duration = matchMedia("(prefers-reduced-motion: reduce)").matches ? 0 : 220;
    const options = { duration, easing: "cubic-bezier(.2,.75,.3,1)" };
    const outgoing = previous.animate([{ transform: "translateX(0)" }, { transform: `translateX(${-direction * 105}%)` }], options);
    const incoming = next.animate([{ transform: `translateX(${direction * 105}%)` }, { transform: "translateX(0)" }], options);
    let finished = false;
    const finish = () => {
      if (finished) return;
      finished = true;
      incoming.onfinish = null;
      previous.hidden = true;
      outgoing.cancel(); incoming.cancel();
      transition = undefined;
    };
    transition = finish;
    incoming.onfinish = finish;
  }

  function closePanel() {
    if (editDialog.open) {
      if (!editSave.disabled) closeTvEditor();
      return true;
    }
    if (get("voice-dialog").open) {
      bridge?.cancelVoice?.();
      dismissVoice();
      return true;
    }
    if (currentPage === 0) return false;
    showPage(currentPage === 1 && settingsReturnPage === 2 && ready() ? 2 : 0);
    return true;
  }

  function openSettings() {
    settingsReturnPage = currentPage;
    showPage(1);
  }

  function openPointer() {
    showPage(2);
  }

  function resetMotion() {
    touch = scrolling = undefined;
    dx = dy = scroll = 0;
    if (frame !== undefined) cancelAnimationFrame(frame);
    frame = undefined;
  }

  function loadTv(ip) {
    const tv = state.televisions.find((entry) => entry.ip === ip);
    name.value = tv?.name || "";
    address.value = tv?.ip || "";
    get("tv-profile-address").textContent = tv?.ip || "";
    get("manual-tv").open = !tv;
  }

  function showAddressError(message) {
    if (message) editAddress.setAttribute("aria-invalid", "true");
    else editAddress.removeAttribute("aria-invalid");
    editError.hidden = !message;
    editError.textContent = message;
  }

  function openTvEditor(tv) {
    editingIp = tv.ip;
    get("edit-tv-name").textContent = tv.name;
    editAddress.value = tv.ip;
    showAddressError("");
    editSave.disabled = false;
    editDialog.showModal();
    editAddress.select();
  }

  function closeTvEditor(ip = editingIp) {
    editAddress.blur();
    editDialog.close();
    editingIp = undefined;
    const edit = Array.from(pairedTvs.querySelectorAll(".edit-tv")).find(button => button.dataset.ip === ip);
    (edit || (pairingManager.hidden ? televisions : pairingManager.querySelector("summary"))).focus();
  }

  function renderPairings() {
    const hadFocus = pairedTvs.contains(document.activeElement);
    pairingManager.hidden = state.televisions.length === 0;
    pairedTvs.replaceChildren(...state.televisions.map((tv) => {
      const row = document.createElement("li");
      row.dataset.ip = tv.ip;
      const profile = document.createElement("div");
      profile.className = "pairing-profile";
      const icon = document.createElement("span");
      icon.className = "pairing-icon";
      icon.setAttribute("aria-hidden", "true");
      const description = document.createElement("div");
      const label = document.createElement("strong");
      label.className = "pairing-name";
      label.textContent = tv.name;
      const ip = document.createElement("span");
      ip.className = "panel-help profile-address";
      ip.textContent = tv.ip;
      description.append(label, ip);
      profile.append(icon, description);
      const actions = document.createElement("div");
      actions.className = "pairing-actions";
      for (const [action, caption, enabled, perform] of [
        ["edit-tv", "Edit IP", bridge?.editTvAddress, () => openTvEditor(tv)],
        ["forget-tv", "Forget", bridge?.forgetTv, () => bridge.forgetTv(tv.ip)],
      ]) {
        const button = document.createElement("button");
        button.type = "button";
        button.className = action;
        button.dataset.ip = tv.ip;
        button.textContent = caption;
        button.disabled = !enabled;
        button.setAttribute("aria-label", `${caption} ${tv.name} (${tv.ip})`);
        button.addEventListener("click", perform);
        actions.append(button);
      }
      row.append(profile, actions);
      return row;
    }));
    if (hadFocus) (pairedTvs.querySelector("button") || televisions).focus();
  }

  function networkState(value) {
    const previousSelection = state.selected;
    const previousProfiles = state.televisions;
    state = value;
    if (previousProfiles.length !== state.televisions.length || previousProfiles.some((tv, index) =>
      tv.ip !== state.televisions[index].ip || tv.name !== state.televisions[index].name)) renderPairings();
    for (const row of pairedTvs.children) row.toggleAttribute("data-connected", ready() && row.dataset.ip === state.selected);
    const textScale = Math.min(2, Math.max(0.8, Number(state.textScale) || 1));
    document.documentElement.style.setProperty("--text-scale", textScale);
    document.documentElement.toggleAttribute("data-large-text", textScale >= 1.25);
    get("button-mode").value = state.buttonMode || (state.hasIr === false ? "wifi" : "ir");
    get("button-mode").querySelector('[value="ir"]').disabled = state.hasIr === false;
    get("button-mode-help").textContent = get("button-mode").value === "ir"
      ? "TV buttons use IR. Point your phone toward the TV."
      : state.hasIr === false ? "This phone uses Wi-Fi. Connect a TV to use its buttons."
      : "Uses Wi-Fi while connected. Falls back to IR when disconnected.";
    refreshButtonStatus();
    updatePageArrows();
    get("mic-mode").value = state.micMode || "dictation";
    get("mic-mode-help").textContent = state.micMode === "offline"
      ? "Recognized on this phone. Supported commands use IR when disconnected."
      : "Speak text, review it, then send it to the TV.";
    get("voice-dictate").setAttribute("aria-label", state.micMode === "offline" ? "Offline voice command" : "Dictate text for TV");
    get("shake-aim").checked = Boolean(state.shakeEnabled);
    get("shake-aim").disabled = !state.hasShake;
    get("shake-strength").value = state.shakeStrength || "balanced";
    get("shake-strength").disabled = !state.hasShake || !state.shakeEnabled;
    if (!get("aim-idle").matches(":active")) get("aim-idle").value = state.aimIdleSeconds || 8;
    get("aim-idle-value").textContent = `${get("aim-idle").value} s`;
    if (previousSelection !== state.selected) {
      draft.value = "";
      pendingDraft = undefined;
    }
    const priorChoice = televisions.value;
    televisions.replaceChildren(new Option("Add a TV…", ""));
    for (const tv of state.televisions) televisions.add(new Option(tv.name, tv.ip));
    televisions.value = previousSelection !== state.selected ? state.selected
      : state.televisions.some((tv) => tv.ip === priorChoice) ? priorChoice : "";
    get("tv-profile-address").textContent = televisions.value;
    if (!name.matches(":focus") && !address.matches(":focus")
        && (previousSelection !== state.selected || !name.value && !address.value)) loadTv(televisions.value);
    const busy = state.state === "connecting";
    name.disabled = address.disabled = busy || ready();
    connect.disabled = !bridge || ready() || busy;
    connect.hidden = ready();
    connect.textContent = busy ? "Connecting…" : "Connect";
    get("open-pointer").hidden = !ready();
    disconnect.hidden = !busy && !ready();
    for (const node of document.querySelectorAll("[data-connection-message]")) {
      node.textContent = state.message || "Install the APK to connect to a TV.";
      node.dataset.state = state.state;
    }
    if (ready()) get("pointer-connection").textContent = state.televisions.find(tv => tv.ip === state.selected)?.name || "Connected to TV";
    const airMouse = ready() && state.aiming;
    handset.classList.toggle("air-mouse-on", airMouse);
    get("wheel").querySelector(".wheel-label").textContent = airMouse ? "Click" : "OK";
    get("wheel").setAttribute("aria-label", airMouse ? "Mouse click, swipe up or down to scroll" : "OK, swipe up or down for directional steps");
    get("wheel-hint").textContent = airMouse ? "Wizardry Remote · Air mouse" : "Wizardry Remote";
    get("gyro-view").classList.toggle("aiming", airMouse);
    get("gyro-instruction").textContent = airMouse ? `Air mouse on · Pauses after ${state.aimIdleSeconds || 8} seconds idle` : "Point your phone toward the TV";
    get("ir-status").classList.toggle("paired", ready());
    for (const node of document.querySelectorAll("[data-requires-tv]")) node.disabled = !ready();
    get("send-text").disabled = !ready() || pendingDraft !== undefined;
    modeGyro.disabled = !state.hasGyro;
    aim.disabled = !ready() || !state.hasGyro;
    aim.setAttribute("aria-pressed", String(state.aiming));
    aim.textContent = state.aiming ? "Stop aiming" : "Start aiming";
    for (const [property, input] of Object.entries(speedInputs)) {
      if (!input.matches(":active")) input.value = state[property];
      get(input.id + "-value").textContent = (Number(input.value) / 100).toFixed(2).replace(/0$/, "") + "×";
    }
    if (!ready()) resetMotion();
    if (!ready() && currentPage === 2) showPage(0);
  }

  function queueMotion(x, y, amount) {
    if (!ready()) return;
    dx += x; dy += y; scroll += amount;
    if (frame !== undefined) return;
    frame = requestAnimationFrame(() => {
      frame = undefined;
      const x = Math.trunc(dx), y = Math.trunc(dy), amount = Math.trunc(scroll);
      dx -= x; dy -= y; scroll -= amount;
      if (x || y) bridge.move(x, y);
      if (amount) bridge.scroll(amount);
    });
  }

  get("ir-status").addEventListener("click", openSettings);
  get("previous-page").addEventListener("click", () => { if (ready()) showPage(currentPage === 2 ? 0 : 2, -1); });
  get("next-page").addEventListener("click", () => { if (ready()) showPage(currentPage === 2 ? 0 : 2, 1); });
  get("open-pointer").addEventListener("click", openPointer);
  get("pointer-settings").addEventListener("click", openSettings);
  pointerPanel.addEventListener("scroll", () => {
    pointerPanel.toggleAttribute("data-scrolled", pointerPanel.scrollTop > 1);
  }, { passive: true });
  for (const button of document.querySelectorAll("[data-close-panel]")) {
    button.addEventListener("click", closePanel);
  }
  get("page-deck").addEventListener("pointerdown", (event) => {
    if (currentPage === 1) return;
    if (!event.isPrimary || event.button !== 0 || event.target.closest("button,input,textarea,select,a,#touchpad,#scrollpad,#wheel")) return;
    get("page-deck").setPointerCapture(event.pointerId);
    swipe = { id: event.pointerId, x: event.clientX, y: event.clientY };
  });
  get("page-deck").addEventListener("pointerup", (event) => {
    if (swipe?.id !== event.pointerId) return;
    const dx = event.clientX - swipe.x, dy = event.clientY - swipe.y;
    swipe = undefined;
    if (Math.abs(dx) < 50 || Math.abs(dx) < Math.abs(dy) * 1.5) return;
    const direction = dx < 0 ? 1 : -1;
    if (currentPage !== 1) showPage(currentPage === 0 ? 2 : 0, direction);
  });
  get("page-deck").addEventListener("pointercancel", () => { swipe = undefined; });
  document.addEventListener("keydown", (event) => {
    if (event.key === "Escape" && closePanel()) event.preventDefault();
    if (!event.altKey || !["ArrowLeft", "ArrowRight"].includes(event.key)) return;
    event.preventDefault();
    const direction = event.key === "ArrowLeft" ? -1 : 1;
    if (currentPage !== 1) showPage(currentPage === 0 ? 2 : 0, direction);
  });
  televisions.addEventListener("change", () => {
    bridge?.disconnect();
    if (televisions.value) bridge?.selectTv(televisions.value);
    loadTv(televisions.value);
  });
  get("connect-tv").addEventListener("submit", (event) => {
    event.preventDefault();
    name.blur(); address.blur();
    bridge?.connect(address.value.trim(), name.value.trim());
  });
  get("connect-tv").addEventListener("invalid", () => { get("manual-tv").open = true; }, true);
  get("edit-tv-form").addEventListener("submit", (event) => {
    event.preventDefault();
    if (!editingIp || editSave.disabled) return;
    const ip = editAddress.value.trim();
    if (ip === editingIp) { closeTvEditor(); return; }
    showAddressError("");
    editSave.disabled = true;
    bridge.editTvAddress(editingIp, ip);
  });
  editAddress.addEventListener("input", () => showAddressError(""));
  get("edit-tv-cancel").addEventListener("click", () => { if (!editSave.disabled) closeTvEditor(); });
  editDialog.addEventListener("cancel", (event) => {
    event.preventDefault();
    if (!editSave.disabled) closeTvEditor();
  });
  disconnect.addEventListener("click", () => bridge?.disconnect());
  get("search-tvs").addEventListener("click", () => {
    if (bridge?.searchTvs) {
      get("search-tvs").disabled = true;
      get("discovery-message").textContent = "Looking for LG TVs…";
      get("discovered-tvs").replaceChildren();
      bridge.searchTvs();
    } else {
      get("discovery-message").textContent = "Install the Android APK to search your network.";
    }
  });
  for (const input of Object.values(speedInputs)) {
    input.addEventListener("input", () => {
      const property = Object.keys(speedInputs).find((key) => speedInputs[key] === input);
      state[property] = Number(input.value);
      get(input.id + "-value").textContent = (Number(input.value) / 100).toFixed(2).replace(/0$/, "") + "×";
    });
    input.addEventListener("change", () => bridge?.sensitivity(input.dataset.sensitivity, Number(input.value)));
  }
  get("pointer-modes").addEventListener("change", () => {
    resetMotion();
    bridge?.aim(false);
    touchpad.hidden = modeGyro.checked;
    get("gyro-view").hidden = !modeGyro.checked;
  });
  aim.addEventListener("click", () => bridge?.aim(!state.aiming));
  get("shake-aim").addEventListener("change", (event) => bridge?.shakeEnabled?.(event.target.checked));
  get("shake-strength").addEventListener("change", (event) => bridge?.shakeStrength?.(event.target.value));
  get("aim-idle").addEventListener("input", event => { get("aim-idle-value").textContent = `${event.target.value} s`; });
  get("aim-idle").addEventListener("change", event => bridge?.aimIdleSeconds?.(Number(event.target.value)));
  get("button-mode").addEventListener("change", event => bridge?.buttonMode?.(event.target.value));
  get("pointer-click").addEventListener("click", () => bridge?.click());

  touchpad.addEventListener("pointerdown", (event) => {
    if (!ready() || !event.isPrimary || event.button !== 0) return;
    touchpad.setPointerCapture(event.pointerId);
    touch = { id: event.pointerId, x: event.clientX, y: event.clientY, moved: false, start: event.timeStamp };
  });
  touchpad.addEventListener("pointermove", (event) => {
    if (touch?.id !== event.pointerId) return;
    const x = event.clientX - touch.x, y = event.clientY - touch.y;
    if (!touch.moved && Math.hypot(x, y) < 5) return;
    touch.moved = true;
    touch.x = event.clientX; touch.y = event.clientY;
    const gain = 1.65 * state.touchSpeed / 100;
    queueMotion(x * gain, y * gain, 0);
  });
  touchpad.addEventListener("pointerup", (event) => {
    if (touch?.id !== event.pointerId) return;
    if (!touch.moved && event.timeStamp - touch.start < 400) bridge.click();
    touch = undefined;
  });
  touchpad.addEventListener("click", (event) => { if (ready() && event.detail === 0) bridge.click(); });
  touchpad.addEventListener("keydown", (event) => {
    const arrows = { ArrowUp: [0, -15], ArrowDown: [0, 15], ArrowLeft: [-15, 0], ArrowRight: [15, 0] };
    if (!arrows[event.key]) return;
    event.preventDefault();
    queueMotion(...arrows[event.key], 0);
  });
  scrollpad.addEventListener("pointerdown", (event) => {
    if (!ready() || !event.isPrimary || event.button !== 0) return;
    scrollpad.setPointerCapture(event.pointerId);
    scrolling = { id: event.pointerId, y: event.clientY };
  });
  scrollpad.addEventListener("pointermove", (event) => {
    if (scrolling?.id !== event.pointerId) return;
    const amount = event.clientY - scrolling.y;
    scrolling.y = event.clientY;
    queueMotion(0, 0, amount * state.wheelSpeed / 100);
  });
  scrollpad.addEventListener("pointerup", () => { scrolling = undefined; });
  for (const type of ["pointercancel", "lostpointercapture"]) {
    touchpad.addEventListener(type, () => { touch = undefined; });
    scrollpad.addEventListener(type, () => { scrolling = undefined; });
  }
  scrollpad.addEventListener("keydown", (event) => {
    if (event.key !== "ArrowUp" && event.key !== "ArrowDown") return;
    event.preventDefault();
    queueMotion(0, 0, (event.key === "ArrowUp" ? -24 : 24) * state.wheelSpeed / 100);
  });
  for (const pad of [touchpad, scrollpad]) {
    pad.addEventListener("wheel", (event) => {
      if (!ready()) return;
      event.preventDefault();
      const scale = event.deltaMode === 1 ? 16 : event.deltaMode === 2 ? 100 : 1;
      queueMotion(0, 0, Math.max(-120, Math.min(120, event.deltaY * scale)) * state.wheelSpeed / 100);
    }, { passive: false });
  }

  get("focus-keyboard").addEventListener("click", () => {
    const open = get("text-form").hidden;
    keyboardOpen(open);
    if (open) draft.focus();
  });
  draft.addEventListener("focus", () => {
    bridge?.aim(false);
    bridge?.showKeyboard?.();
    requestAnimationFrame(() => draft.scrollIntoView({ block: "nearest" }));
  });
  function revealFocusedDraft() {
    if (!get("text-form").hidden && document.activeElement === draft)
      requestAnimationFrame(() => draft.scrollIntoView({ block: "nearest" }));
  }
  window.addEventListener("resize", revealFocusedDraft);
  window.visualViewport?.addEventListener("resize", revealFocusedDraft);
  draft.addEventListener("keydown", (event) => {
    if (event.key !== "Enter" || event.isComposing || event.keyCode === 229) return;
    event.preventDefault();
    if (!event.repeat) get("text-form").requestSubmit();
  });
  get("text-form").addEventListener("submit", (event) => {
    event.preventDefault();
    if (!ready() || !draft.value || pendingDraft !== undefined) return;
    pendingDraft = draft.value;
    draftTarget = state.selected;
    get("send-text").disabled = true;
    get("text-result").textContent = "Sending…";
    bridge.sendText(draft.value);
  });
  get("tv-backspace").addEventListener("click", () => bridge?.textKey("delete"));
  get("tv-enter").addEventListener("click", () => bridge?.textKey("enter"));
  function dictate() {
    if (!ready()) { window.remoteUi.tell("Connect to a TV in Settings first."); return; }
    openPointer();
    keyboardOpen(true);
    if (bridge) bridge.dictate();
    else window.remoteUi.tell("Install the Android APK to use dictation.");
  }
  get("dictate").addEventListener("click", dictate);
  get("mic-mode").addEventListener("change", (event) => bridge?.micMode?.(event.target.value));
  get("voice-dictate").addEventListener("click", () => {
    if (state.micMode !== "offline") { dictate(); return; }
    bridge?.aim(false);
    clearTimeout(voiceCloseTimer);
    if (!get("voice-dialog").open) get("voice-dialog").showModal();
    get("voice-status").textContent = "Preparing offline voice…";
    get("voice-close").textContent = "Cancel";
    bridge?.microphone?.();
  });
  get("voice-close").addEventListener("click", () => { bridge?.cancelVoice?.(); dismissVoice(); });
  get("voice-dialog").addEventListener("cancel", () => { clearTimeout(voiceCloseTimer); bridge?.cancelVoice?.(); });
  document.addEventListener("visibilitychange", () => {
    if (document.hidden) { resetMotion(); remoteInteracting = false; }
    updateShakeContext();
  });
  handset.addEventListener("pointerdown", () => { remoteInteracting = true; updateShakeContext(); });
  for (const type of ["pointerup", "pointercancel", "lostpointercapture"]) {
    handset.addEventListener(type, () => { remoteInteracting = false; updateShakeContext(); });
  }

  Object.assign(window.remoteUi, {
    refreshButtonStatus,
    buttonUnavailableMessage() {
      return state.hasIr === false ? "Connect a TV in Settings. This phone has no IR blaster." : get("ir-status").dataset.status;
    },
    voiceStatus(active, message) {
      clearTimeout(voiceCloseTimer);
      if (!get("voice-dialog").open && active && !document.hidden) get("voice-dialog").showModal();
      get("voice-status").textContent = message;
      get("voice-close").textContent = active ? "Cancel" : "Close";
      if (!active && get("voice-dialog").open) voiceCloseTimer = setTimeout(() => {
        dismissVoice();
        if (!document.hidden) window.remoteUi.tell(message);
      }, 1800);
      else if (!active && !document.hidden && message !== "Offline voice stopped.") window.remoteUi.tell(message);
    },
    networkState, closePanel,
    tvAddressResult(oldIp, newIp, error) {
      if (editingIp !== oldIp || !editDialog.open) return;
      editSave.disabled = false;
      if (error) {
        showAddressError(error);
        editAddress.focus();
      } else {
        closeTvEditor(newIp);
        window.remoteUi.tell("TV address updated.");
      }
    },
    discovery(searching, results, message) {
      get("search-tvs").disabled = searching;
      get("search-tvs").textContent = searching ? "Searching…" : "Search again";
      get("discovery-message").textContent = message;
      const choices = results.map((tv) => {
        const button = document.createElement("button");
        button.type = "button";
        button.textContent = tv.name + " · " + tv.ip;
        button.addEventListener("click", () => {
          bridge?.disconnect();
          const saved = state.televisions.find((entry) => entry.ip === tv.ip);
          if (saved) {
            televisions.value = tv.ip;
            bridge?.selectTv(tv.ip);
          } else {
            televisions.value = "";
          }
          name.value = saved?.name || tv.name;
          address.value = tv.ip;
          get("manual-tv").open = true;
          name.disabled = address.disabled = false;
          connect.disabled = false;
          connect.focus();
        });
        return button;
      });
      get("discovered-tvs").replaceChildren(...choices);
    },
    searchStopped() {
      if (get("search-tvs").disabled) get("discovery-message").textContent = "Search paused. Tap Search to try again.";
      get("search-tvs").disabled = false;
      get("search-tvs").textContent = "Search";
    },
    textFocus(focused) {
      get("text-focus").textContent = focused ? "TV text field selected." : "Select a text field on the TV.";
    },
    textResult(id, success, message) {
      if (id === "draft" || id.startsWith("text-insert-")) {
        if (success && pendingDraft !== undefined && draftTarget === state.selected && draft.value === pendingDraft) draft.value = "";
        pendingDraft = undefined;
        get("send-text").disabled = !ready();
      }
      get("text-result").textContent = message;
    },
    dictation(text) {
      openPointer();
      keyboardOpen(true);
      draft.value = text.slice(0, 4000);
      get("text-result").textContent = "Review the words, then tap Send text.";
    },
    scrollWheel(direction) {
      if (!ready()) return false;
      bridge.scroll(Math.round(direction * 24 * state.wheelSpeed / 100));
      return true;
    },
  });
  if (bridge?.networkState) networkState(JSON.parse(bridge.networkState()));
  else networkState({ ...state, message: "Install the APK to connect to a TV." });
  updateShakeContext();
})();
