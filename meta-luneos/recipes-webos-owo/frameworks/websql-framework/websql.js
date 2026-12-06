/*
 * Copyright (c) 2026 Herman van Hazendonk <github.com@herrie.org>
 *
 * SPDX-License-Identifier: Apache-2.0
 *
 * WebSQL for legacy webOS apps, on SQLite compiled to WebAssembly (sql.js).
 *
 * Mojo keeps app data in WebSQL (Mojo.Depot is a table layout over
 * openDatabase), and Enyo 1 apps and plain pages call openDatabase
 * themselves. Chromium removed WebSQL, so window.openDatabase is undefined
 * and an app's first store of anything throws. This file puts the API back
 * where it is missing, and steps aside where the browser still has it.
 *
 * The API is the one webOS WebKit had: openDatabase(name, version,
 * displayName, size[, creationCallback]); transaction, readTransaction and
 * changeVersion; transactions on one database run one at a time; statement
 * callbacks may queue more statements into the same transaction; a statement
 * error callback keeps the transaction alive unless it returns something true
 * or throws.
 *
 * Storage: each database is one SQLite image per application and database
 * name, kept in IndexedDB and written after every transaction that changed
 * it. Its version string is kept in localStorage, which is synchronous, so
 * openDatabase can refuse a version mismatch the way WebKit did. Windows of
 * one app that share an opener (Mojo stages) share one engine, so they see
 * one database, not a copy each.
 *
 * sql-wasm.js and the engine (sql-wasm-binary.js, the .wasm as base64) are
 * loaded on the first openDatabase, from script tags: no XHR or fetch of a
 * file:// URL is needed.
 */
(function () {
	"use strict";
	if (typeof window.openDatabase === "function" && !window.openDatabase.luneos) {
		return;
	}

	var BASE = "/usr/palm/frameworks/websql/";
	var IDB_NAME = "luneos-websql", IDB_STORE = "databases";
	var VERSION_KEY = "luneos.websql.version.";

	var CODES = {UNKNOWN_ERR: 0, DATABASE_ERR: 1, VERSION_ERR: 2, TOO_LARGE_ERR: 3,
		QUOTA_ERR: 4, SYNTAX_ERR: 5, CONSTRAINT_ERR: 6, TIMEOUT_ERR: 7};
	function SQLError(code, message) {
		this.code = code;
		this.message = message;
	}
	for (var c in CODES) {
		SQLError[c] = CODES[c];
		SQLError.prototype[c] = CODES[c];
	}

	function domError(code, name, message) {
		var e;
		try {
			e = new DOMException(message, name);
		} catch (x) {
			e = new Error(message);
			e.name = name;
		}
		if (e.code !== code) {
			try { Object.defineProperty(e, "code", {value: code}); } catch (y) {}
		}
		return e;
	}
	var INVALID_STATE_ERR = 11;

	function async(fn) {
		setTimeout(fn, 0);
	}

	function report(e) {
		// an exception from an app callback must not stop the queue; let the
		// page's error handling see it, as it would have on the device
		async(function () { throw e; });
	}

	// What an SQLite error message says it is.
	function sqlError(e) {
		var m = String(e && e.message || e);
		var code = CODES.DATABASE_ERR;
		if (/syntax error|no such (table|column)|incomplete input|unrecognized token/i.test(m)) {
			code = CODES.SYNTAX_ERR;
		} else if (/constraint/i.test(m)) {
			code = CODES.CONSTRAINT_ERR;
		} else if (/database or disk is full|too big/i.test(m)) {
			code = CODES.QUOTA_ERR;
		}
		return new SQLError(code, m);
	}

	function appKey() {
		var m = /\/applications\/([^\/]+)\//.exec(location.pathname);
		if (m) {
			return m[1];
		}
		try {
			if (window.PalmSystem && PalmSystem.identifier) {
				return String(PalmSystem.identifier).split(" ")[0];
			}
		} catch (e) {}
		return location.pathname.replace(/\/[^\/]*$/, "");
	}

	/*
	 * The window whose engine this one uses: the furthest same-origin opener
	 * that has one, else this window.
	 */
	function home() {
		var w = window, seen = 0;
		try {
			while (w.opener && w.opener !== w && seen++ < 8 && w.opener.__luneosWebSql) {
				w = w.opener;
			}
		} catch (e) {}
		return w;
	}

	/* ---- engine: sql.js, loaded once per home window ---------------------- */

	function engine() {
		var h = home();
		if (h.__luneosWebSql) {
			return h.__luneosWebSql;
		}
		var E = {sql: null, failed: null, waiting: [], dbs: {}};
		h.__luneosWebSql = E;
		window.__luneosWebSql = E;
		loadSqlJs(h, function (SQL, err) {
			E.sql = SQL;
			E.failed = SQL ? null : (err || "SQLite could not be loaded");
			var w = E.waiting;
			E.waiting = [];
			for (var i = 0; i < w.length; i++) {
				w[i]();
			}
		});
		return E;
	}

	function whenLoaded(E, fn) {
		if (E.sql || E.failed) {
			async(fn);
		} else {
			E.waiting.push(fn);
		}
	}

	function addScript(w, src, done) {
		var s = w.document.createElement("script");
		s.src = src;
		s.onload = function () { done(true); };
		s.onerror = function () { done(false); };
		(w.document.head || w.document.documentElement).appendChild(s);
	}

	function loadSqlJs(w, done) {
		function init() {
			var bytes;
			try {
				var b64 = w.__luneosSqlWasm, bin = w.atob(b64);
				bytes = new Uint8Array(bin.length);
				for (var i = 0; i < bin.length; i++) {
					bytes[i] = bin.charCodeAt(i);
				}
				w.__luneosSqlWasm = null;
			} catch (e) {
				return done(null, "SQLite engine missing: " + e);
			}
			w.initSqlJs({wasmBinary: bytes}).then(function (SQL) {
				done(SQL);
			}, function (e) {
				done(null, "SQLite engine failed to start: " + e);
			});
		}
		if (w.initSqlJs && w.__luneosSqlWasm) {
			return init();
		}
		addScript(w, BASE + "sql-wasm.js", function (ok) {
			if (!ok || !w.initSqlJs) {
				return done(null, "cannot load " + BASE + "sql-wasm.js");
			}
			addScript(w, BASE + "sql-wasm-binary.js", function (ok2) {
				if (!ok2 || !w.__luneosSqlWasm) {
					return done(null, "cannot load " + BASE + "sql-wasm-binary.js");
				}
				init();
			});
		});
	}

	/* ---- storage --------------------------------------------------------- */

	function idb(fn) {
		var req;
		try {
			req = indexedDB.open(IDB_NAME, 1);
		} catch (e) {
			return fn(null);
		}
		req.onupgradeneeded = function () {
			req.result.createObjectStore(IDB_STORE);
		};
		req.onsuccess = function () { fn(req.result); };
		req.onerror = function () { fn(null); };
	}

	function loadImage(key, fn) {
		idb(function (db) {
			if (!db) {
				return fn(null);
			}
			var r;
			try {
				r = db.transaction(IDB_STORE, "readonly").objectStore(IDB_STORE).get(key);
			} catch (e) {
				db.close();
				return fn(null);
			}
			r.onsuccess = function () {
				db.close();
				fn(r.result ? new Uint8Array(r.result) : null);
			};
			r.onerror = function () {
				db.close();
				fn(null);
			};
		});
	}

	function saveImage(key, bytes, fn) {
		idb(function (db) {
			if (!db) {
				return fn(false);
			}
			try {
				var t = db.transaction(IDB_STORE, "readwrite");
				t.objectStore(IDB_STORE).put(bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.byteLength), key);
				t.oncomplete = function () { db.close(); fn(true); };
				t.onerror = t.onabort = function () { db.close(); fn(false); };
			} catch (e) {
				db.close();
				fn(false);
			}
		});
	}

	function storedVersion(key) {
		try {
			return localStorage.getItem(VERSION_KEY + key);
		} catch (e) {
			return null;
		}
	}

	function storeVersion(key, v) {
		try {
			localStorage.setItem(VERSION_KEY + key, v);
		} catch (e) {}
	}

	/* ---- one database ---------------------------------------------------- */

	/*
	 * The state of one database, shared by every Database object opened on it
	 * in this engine: its SQLite handle once loaded, and the transactions
	 * waiting to run, one at a time.
	 */
	function DbState(E, key) {
		this.E = E;
		this.key = key;
		this.db = null;
		this.error = null;
		this.queue = [];
		this.running = false;
		this.saving = false;
		this.dirty = false;
		var self = this;
		whenLoaded(E, function () {
			if (!E.sql) {
				self.error = E.failed;
				return self.next();
			}
			loadImage(key, function (bytes) {
				try {
					self.db = bytes ? new E.sql.Database(bytes) : new E.sql.Database();
				} catch (e) {
					// a stored image SQLite cannot read: start empty
					// rather than leave the app with no database at all
					self.db = new E.sql.Database();
				}
				self.next();
			});
		});
	}

	DbState.prototype.loaded = function () {
		return !!(this.db || this.error);
	};

	DbState.prototype.enqueue = function (t) {
		this.queue.push(t);
		if (this.loaded() && !this.running) {
			var self = this;
			async(function () { self.next(); });
		}
	};

	DbState.prototype.next = function () {
		if (this.running || !this.loaded() || !this.queue.length) {
			return;
		}
		this.running = true;
		var t = this.queue.shift();
		var self = this;
		t.run(function () {
			self.running = false;
			async(function () { self.next(); });
		});
	};

	DbState.prototype.changes = function () {
		try {
			return this.db.exec("SELECT total_changes()")[0].values[0][0];
		} catch (e) {
			return 0;
		}
	};

	DbState.prototype.persist = function () {
		if (this.saving) {
			this.dirty = true;
			return;
		}
		var bytes;
		try {
			bytes = this.db.export();
		} catch (e) {
			return;
		}
		this.saving = true;
		this.dirty = false;
		var self = this;
		saveImage(this.key, bytes, function () {
			self.saving = false;
			if (self.dirty) {
				self.persist();
			}
		});
	};

	/* ---- results --------------------------------------------------------- */

	function ResultSet(rows, rowsAffected, insertId) {
		var list = {length: rows.length};
		list.item = function (i) {
			if (i < 0 || i >= rows.length) {
				return null;
			}
			return rows[i];
		};
		this.rows = list;
		this.rowsAffected = rowsAffected;
		Object.defineProperty(this, "insertId", {
			enumerable: true,
			get: function () {
				if (insertId === undefined) {
					throw domError(15, "InvalidAccessError", "no row was inserted");
				}
				return insertId;
			}
		});
	}

	// webOS's WebKit (its V8 bindings, V8SQLTransactionCustom.cpp) bound
	// numbers as numbers, null as NULL, and everything else as its string:
	// undefined too, as "undefined" (WebKit's JavaScriptCore bindings, as in
	// Safari, made that NULL). Apps rely on it: BibleZ HD stores a module's
	// missing language and skips the text "undefined" when it lists them;
	// a NULL there ends its language list before the first entry.
	function bindable(args) {
		var out = [];
		for (var i = 0; args && i < args.length; i++) {
			var a = args[i];
			if (a === null) {
				out.push(null);
			} else if (typeof a === "number") {
				out.push(a);
			} else {
				out.push(String(a));
			}
		}
		return out;
	}

	function runStatement(db, sql, args) {
		var stmt = db.prepare(sql);
		var rows = [];
		try {
			stmt.bind(bindable(args));
			while (stmt.step()) {
				rows.push(stmt.getAsObject());
			}
		} finally {
			stmt.free();
		}
		var affected = db.getRowsModified();
		var insertId;
		if (affected > 0 && /^\s*(insert|replace)\b/i.test(sql)) {
			insertId = db.exec("SELECT last_insert_rowid()")[0].values[0][0];
		}
		if (!/^\s*(insert|update|delete|replace)\b/i.test(sql)) {
			affected = 0;
		}
		return new ResultSet(rows, affected, insertId);
	}

	/* ---- transactions ---------------------------------------------------- */

	function Transaction(state, readOnly, callback, errorCallback, successCallback, preflight, postflight) {
		this.state = state;
		this.readOnly = readOnly;
		this.callback = callback;
		this.errorCallback = errorCallback;
		this.successCallback = successCallback;
		this.preflight = preflight;
		this.postflight = postflight;
		this.statements = [];
		this.active = false;
	}

	Transaction.prototype.run = function (finished) {
		var self = this, st = this.state, db = st.db;
		var tx = new SQLTransaction(this);

		function fail(err) {
			if (db) {
				try { db.exec("ROLLBACK"); } catch (e) {}
			}
			self.active = false;
			if (self.errorCallback) {
				try {
					self.errorCallback(err);
				} catch (e) {
					report(e);
				}
			}
			finished();
		}

		if (!db) {
			return fail(new SQLError(CODES.UNKNOWN_ERR, st.error || "no database"));
		}
		if (this.preflight) {
			var pe = this.preflight();
			if (pe) {
				return fail(pe);
			}
		}
		var before = st.changes();
		try {
			db.exec(this.readOnly ? "BEGIN DEFERRED" : "BEGIN IMMEDIATE");
		} catch (e) {
			return fail(sqlError(e));
		}
		this.active = true;
		if (this.callback) {
			try {
				this.callback(tx);
			} catch (e) {
				report(e);
				return fail(new SQLError(CODES.UNKNOWN_ERR, "the transaction callback raised an exception"));
			}
		}
		while (this.statements.length) {
			var s = this.statements.shift(), rs, err = null;
			if (this.readOnly && !/^\s*(select|pragma|explain|with)\b/i.test(s.sql)) {
				err = new SQLError(CODES.DATABASE_ERR, "a read-only transaction cannot change the database");
			} else {
				try {
					rs = runStatement(db, s.sql, s.args);
				} catch (e) {
					err = sqlError(e);
				}
			}
			if (!err) {
				if (s.success) {
					try {
						s.success(tx, rs);
					} catch (e) {
						report(e);
						return fail(new SQLError(CODES.UNKNOWN_ERR, "the statement callback raised an exception"));
					}
				}
				continue;
			}
			// WebKit, as webOS had it, went on unless the error callback
			// returned something true or threw: the standard says only
			// "false" goes on, but apps create their tables from the
			// error callback of a first SELECT and return nothing.
			var keepGoing = false;
			if (s.error) {
				try {
					keepGoing = !s.error(tx, err);
				} catch (e) {
					report(e);
				}
			}
			if (!keepGoing) {
				return fail(err);
			}
		}
		if (this.postflight) {
			this.postflight();
		}
		try {
			db.exec("COMMIT");
		} catch (e) {
			return fail(sqlError(e));
		}
		this.active = false;
		if (st.changes() !== before) {
			st.persist();
		}
		if (this.successCallback) {
			try {
				this.successCallback();
			} catch (e) {
				report(e);
			}
		}
		finished();
	};

	function SQLTransaction(t) {
		this.executeSql = function (sql, args, success, error) {
			if (!t.active) {
				throw domError(INVALID_STATE_ERR, "InvalidStateError", "SQL execution is disallowed: the transaction is not active");
			}
			t.statements.push({sql: String(sql), args: args, success: success, error: error});
		};
	}

	/* ---- Database -------------------------------------------------------- */

	function Database(state, key) {
		Object.defineProperty(this, "version", {
			enumerable: true,
			get: function () { return storedVersion(key) || ""; }
		});
		this.transaction = function (cb, err, ok) {
			state.enqueue(new Transaction(state, false, cb, err, ok));
		};
		this.readTransaction = function (cb, err, ok) {
			state.enqueue(new Transaction(state, true, cb, err, ok));
		};
		this.changeVersion = function (oldVersion, newVersion, cb, err, ok) {
			var nv = String(newVersion);
			state.enqueue(new Transaction(state, false, cb, err, ok, function () {
				if ((storedVersion(key) || "") !== String(oldVersion)) {
					return new SQLError(CODES.VERSION_ERR, "current version of the database and `oldVersion` argument do not match");
				}
				return null;
			}, function () {
				storeVersion(key, nv);
			}));
		};
		this.__name = key;
	}

	// No declared parameters: the device's openDatabase.length was 0, and a name
	// and a version were all it needed; the display name and size only ever fed
	// quota prompts webOS never showed.
	function openDatabase() {
		var name = String(arguments[0] === undefined ? "" : arguments[0]);
		var version = arguments[1] === null || arguments[1] === undefined ? "" : String(arguments[1]);
		var creationCallback = typeof arguments[4] === "function" ? arguments[4] : null;
		var key = appKey() + "/" + name;
		var current = storedVersion(key);
		var created = current === null;
		if (!created && version !== "" && version !== current) {
			throw domError(INVALID_STATE_ERR, "InvalidStateError",
				"INVALID_STATE_ERR: DOM Exception 11: unable to open database, version mismatch, '" +
				version + "' does not match the currentVersion of '" + current + "'");
		}
		if (created) {
			// a new database with a creation callback starts at version "",
			// and the callback is where the app sets it up
			storeVersion(key, creationCallback ? "" : version);
		}
		var E = engine();
		var state = E.dbs[key] || (E.dbs[key] = new DbState(E, key));
		var db = new Database(state, key);
		if (created && creationCallback) {
			async(function () {
				try {
					creationCallback(db);
				} catch (e) {
					report(e);
				}
			});
		}
		return db;
	}
	openDatabase.luneos = true;

	window.openDatabase = openDatabase;
	window.SQLError = window.SQLError || SQLError;
	window.SQLException = window.SQLException || SQLError;
}());
