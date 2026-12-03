/*
 * media.js - the webOS media extensions for legacy apps, on HTML5 media
 *
 * Copyright (c) 2026 Herman van Hazendonk
 * SPDX-License-Identifier: Apache-2.0
 *
 * webOS's WebKit gave pages more than the HTML5 media elements:
 *
 *  - Media.Event and Media.AudioClass, names for media events and for the
 *    audio classes the system routes sound by;
 *  - AudioTag.extendElement and VideoTag.extendElement, which turn a <div>
 *    of a scene into an audio or video element;
 *  - a .palm object on every media element (audioClass, errorDetails,
 *    bitrate, fitMode, ...);
 *  - the "x-palm-connect" event, sent once the element reached the media
 *    server. Apps were told not to set src or play before it came, so many
 *    wait for it.
 *
 * Apps load this file as /usr/palm/frameworks/media/media.js (it was a file
 * on webOS 1.x and built into the browser later; webOS 2.x and 3.x images
 * have no such file); Mojo's mojo-compat.js loads it for the apps that used
 * the built-in names without loading anything.
 *
 * Here the elements are Chromium's own, and sound goes wherever the page's
 * sound goes: an audio class is kept but routes nothing, and "x-palm-connect"
 * comes at once, as there is no server to wait for. The values of the
 * Media.Event names are the events' own names; of the Media.AudioClass
 * values only "media" is documented, the others are names of our own that
 * only ever come back to this file.
 */
(function (win) {
	"use strict";
	if (win.Media && win.Media.Event && win.AudioTag) {
		return;
	}
	var doc = win.document;
	var MediaElement = win.HTMLMediaElement;
	if (!doc || !MediaElement) {
		return;
	}

	var Media = win.Media = win.Media || {};
	Media.Event = {
		ABORT: "abort", CANPLAY: "canplay", CANPLAYTHROUGH: "canplaythrough",
		CANSHOWFIRSTFRAME: "canshowfirstframe", DURATIONCHANGE: "durationchange",
		EMPTIED: "emptied", ENDED: "ended", ERROR: "error", LOAD: "load",
		LOADEDFIRSTFRAME: "loadedfirstframe", LOADEDMETADATA: "loadedmetadata",
		LOADSTART: "loadstart", PAUSE: "pause", PLAY: "play", PROGRESS: "progress",
		SEEKED: "seeked", SEEKING: "seeking", STALLED: "stalled",
		TIMEUPDATE: "timeupdate", WAITING: "waiting",
		X_PALM_CONNECT: "x-palm-connect", X_PALM_DISCONNECT: "x-palm-disconnect",
		X_PALM_RENDER_MODE: "x-palm-render-mode", X_PALM_SUCCESS: "x-palm-success",
		X_PALM_WATCHDOG: "x-palm-watchdog"
	};
	Media.AudioClass = {
		MEDIA: "media", APPLICATION: "defaultapp", DEFAULTAPP: "defaultapp",
		FEEDBACK: "feedback", ALERT: "alert", NOTIFICATION: "notification",
		RINGTONE: "ringtone", NAVIGATION: "navigation", ALARM: "alarm"
	};

	// Events of the old media draft that Chromium no longer sends, and the
	// one each became: a listener for the old name hears the new one.
	var RENAMED = {
		load: "canplaythrough",
		loadedfirstframe: "loadeddata",
		canshowfirstframe: "loadeddata"
	};
	var CONNECT = "x-palm-connect";

	function deliver(el, listener, type) {
		var ev = {
			type: type, target: el, currentTarget: el, srcElement: el,
			bubbles: false, cancelable: false, timeStamp: Date.now(),
			preventDefault: function () {}, stopPropagation: function () {}
		};
		try {
			if (typeof listener === "function") {
				listener.call(el, ev);
			} else if (listener && typeof listener.handleEvent === "function") {
				listener.handleEvent(ev);
			}
		} catch (e) {
			if (win.console) {
				win.console.error("media.js: " + type + " listener: " + (e && e.stack || e));
			}
		}
	}

	var add = MediaElement.prototype.addEventListener;
	var remove = MediaElement.prototype.removeEventListener;
	MediaElement.prototype.addEventListener = function (type, listener, options) {
		var t = String(type);
		add.call(this, type, listener, options);
		if (RENAMED.hasOwnProperty(t)) {
			add.call(this, RENAMED[t], listener, options);
		} else if (t === CONNECT && listener) {
			// connected from the start: say so to each listener, after the
			// caller has finished setting up, as the media server did
			var el = this;
			win.setTimeout(function () { deliver(el, listener, CONNECT); }, 0);
		}
	};
	MediaElement.prototype.removeEventListener = function (type, listener, options) {
		var t = String(type);
		remove.call(this, type, listener, options);
		if (RENAMED.hasOwnProperty(t)) {
			remove.call(this, RENAMED[t], listener, options);
		}
	};

	// .palm: kept per element
	var FIT = {fit: "contain", fill: "cover"};
	function palmOf(el) {
		var state = {
			audioClass: el.getAttribute("x-palm-media-audio-class") || "defaultapp",
			fitMode: "fit", renderMode: "overlay", windowed: false, windowOrientation: "left"
		};
		var p = {
			errorDetails: {errorClass: 0, errorCode: 0, errorValue: 0},
			bitrate: {
				audio: {average: 0, maximum: 0, estimate: true},
				video: {average: 0, maximum: 0, estimate: true}
			},
			bufferingRate: 0,
			consumptionRate: 0,
			setAutoResumeOnCallEnd: function () {},
			setStreamProperty: function () {},
			freeVideoSink: function () { state.renderMode = "null"; },
			setViewRectangle: function (left, top, width, height) {
				el.style.position = "absolute";
				el.style.left = left + "px";
				el.style.top = top + "px";
				el.style.width = width + "px";
				el.style.height = height + "px";
			}
		};
		Object.defineProperty(p, "audioClass", {
			enumerable: true,
			get: function () { return state.audioClass; },
			set: function (v) {
				state.audioClass = String(v);
				el.setAttribute("x-palm-media-audio-class", state.audioClass);
			}
		});
		Object.defineProperty(p, "fitMode", {
			enumerable: true,
			get: function () { return state.fitMode; },
			set: function (v) {
				state.fitMode = String(v);
				if (FIT[state.fitMode]) {
					el.style.objectFit = FIT[state.fitMode];
				}
			}
		});
		["renderMode", "windowed", "windowOrientation"].forEach(function (name) {
			Object.defineProperty(p, name, {
				enumerable: true,
				get: function () { return state[name]; },
				set: function (v) { state[name] = v; }
			});
		});
		return p;
	}
	if (!("palm" in MediaElement.prototype)) {
		var KEY = "__luneosPalm";
		Object.defineProperty(MediaElement.prototype, "palm", {
			configurable: true,
			get: function () {
				if (!Object.prototype.hasOwnProperty.call(this, KEY)) {
					Object.defineProperty(this, KEY, {value: palmOf(this)});
				}
				return this[KEY];
			}
		});
	}

	// AudioTag.extendElement(divOrId[, sceneController]): the <div> becomes
	// an <audio> (or <video>) in its place, with its id, class and style, so
	// a lookup by id finds the media element. An attribute written as
	// "false" (controls="false") meant off, where HTML takes any value as on.
	var BOOLEAN = {autoplay: 1, controls: 1, loop: 1, muted: 1};
	function extender(tag) {
		return {
			extendElement: function (target, controller) {
				var el = target;
				if (typeof target === "string") {
					el = (controller && typeof controller.get === "function") ?
						controller.get(target) : doc.getElementById(target);
				}
				if (!el) {
					throw new Error(tag + "Tag.extendElement: no element " + target);
				}
				if (el instanceof MediaElement) {
					return el;
				}
				var media = doc.createElement(tag);
				for (var i = 0; i < el.attributes.length; i++) {
					var a = el.attributes[i];
					if (BOOLEAN[a.name.toLowerCase()] && /^\s*false\s*$/i.test(a.value)) {
						continue;
					}
					media.setAttribute(a.name, a.value);
				}
				if (tag === "audio" && !media.hasAttribute("controls")) {
					media.style.display = "none";
				}
				if (el.parentNode) {
					el.parentNode.replaceChild(media, el);
				}
				return media;
			}
		};
	}
	win.AudioTag = extender("audio");
	win.VideoTag = extender("video");

	// new Audio(url, div), the old form that put the element in place of the div
	var NativeAudio = win.Audio;
	if (typeof NativeAudio === "function") {
		var LegacyAudio = function (src, div) {
			if (div !== undefined && div !== null) {
				var a = win.AudioTag.extendElement(div);
				if (src !== undefined) {
					a.src = src;
				}
				return a;
			}
			return src === undefined ? new NativeAudio() : new NativeAudio(src);
		};
		LegacyAudio.prototype = NativeAudio.prototype;
		win.Audio = LegacyAudio;
	}
}(window));
