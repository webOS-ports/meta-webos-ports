/*
 * mediaextension 1.0 for legacy apps, on HTML5 media
 *
 * Copyright (c) 2026 Herman van Hazendonk
 * SPDX-License-Identifier: Apache-2.0
 *
 * MojoLoader.require({name: "mediaextension", version: "1.0"}) gave apps
 * MediaExtension.getInstance(element): an object to set the element's audio
 * class on, to ask whether its stream can pause, and to set a video's fit.
 * Each property is kept on the element as the attribute webOS used for it
 * (x-palm-media-audio-class, ...), so media.js's element.palm sees the same
 * audio class. Sound is the page's own: a class routes nothing, and every
 * stream Chromium plays can pause.
 *
 * MojoLoader runs this inside function (MojoLoader, exports, root).
 */
/*global exports */
var MediaExtension = (function () {
	"use strict";
	var ATTRIBUTES = {
		audioClass: "x-palm-media-audio-class",
		streamProperty: "x-palm-media-stream-property",
		extendedErrorValue: "x-palm-media-extended-error",
		instanceUri: "x-palm-media-control"
	};
	var FIT = {fit: "contain", fill: "cover", VIDEO_FIT: "contain", VIDEO_FILL: "cover"};
	var KEY = "__luneosMediaExtension";

	function make(element) {
		var api = {};
		Object.keys(ATTRIBUTES).forEach(function (name) {
			var attribute = ATTRIBUTES[name];
			Object.defineProperty(api, name, {
				enumerable: true,
				get: function () {
					if (name === "audioClass" && element.palm) {
						return element.palm.audioClass;
					}
					return element.getAttribute(attribute);
				},
				set: function (value) {
					if (name === "audioClass" && element.palm) {
						element.palm.audioClass = value;
					}
					element.setAttribute(attribute, value);
				}
			});
		});
		Object.defineProperty(api, "pausable", {enumerable: true, get: function () { return true; }});
		api.setFitMode = function (value) {
			if (FIT[value]) {
				element.style.objectFit = FIT[value];
			}
		};
		Object.defineProperty(api, "fitMode", {
			enumerable: true,
			get: function () { return element.style.objectFit === "cover" ? "fill" : "fit"; },
			set: function (value) { api.setFitMode(value); }
		});
		return api;
	}

	return {
		getInstance: function (element) {
			if (!element || typeof element.getAttribute !== "function") {
				throw new Error("MediaExtension.getInstance: not an element");
			}
			if (!Object.prototype.hasOwnProperty.call(element, KEY)) {
				Object.defineProperty(element, KEY, {value: make(element)});
			}
			return element[KEY];
		}
	};
}());
exports.MediaExtension = MediaExtension;
