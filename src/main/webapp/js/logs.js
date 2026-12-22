/*
 * Logs admin page (admin/logs.ftl): the admin log's warnings and errors as entries, newest first.
 *
 * The page reads the end of admin.log from /admin-api/log.do (LogsAction#tail), up to 1 MB at a time; "Show older"
 * first shows more of what is loaded, then asks for the part before it (end=). A line in the log is
 * "LEVEL yyyy-MM-dd HH:mm:ss [logger] - message" (LoggingConfiguration); the lines after it, e.g. a stack trace, are
 * its details. The same message repeated in a row is shown once, with how often.
 */
(function () {
    "use strict";

    var LINE = /^(TRACE|DEBUG|INFO|WARN|ERROR|FATAL)\s+(\S+ \d{2}:\d{2}:\d{2}) \[([^\]]*)\] - ?(.*)$/;
    var PAGE = 50;

    document.addEventListener("DOMContentLoaded", function () {
        var root = document.getElementById("lg");
        if (!root) {
            return;
        }
        var list = document.getElementById("lg-list");
        var empty = document.getElementById("lg-empty");
        var older = document.getElementById("lg-older");
        var search = document.getElementById("lg-q");

        var texts = {};
        document.getElementById("lg-texts").content.querySelectorAll("[data-k]").forEach(function (el) {
            texts[el.dataset.k] = el.textContent.trim();
        });
        var icons = {};
        document.getElementById("lg-icons").content.querySelectorAll("[data-k]").forEach(function (el) {
            icons[el.dataset.k] = el.firstElementChild;
        });

        var text = "";      // the log text loaded so far
        var from = -1;      // the byte it starts at; 0 when the whole file is loaded
        var entries = [];   // parsed, newest first
        var filter = "all";
        var query = "";
        var shown = PAGE;
        var loading = false;

        function kind(level) {
            return level === "ERROR" || level === "FATAL" ? "error" : level === "WARN" ? "warn" : "other";
        }

        // the text as entries; lines before the first entry belong to one whose start isn't loaded yet
        function parse() {
            var parsed = [];
            var current = null;
            text.split("\n").forEach(function (line) {
                var m = LINE.exec(line);
                if (m) {
                    current = {level: m[1], time: m[2], logger: m[3], msg: m[4], detail: []};
                    parsed.push(current);
                } else if (current && line.trim()) {
                    current.detail.push(line);
                }
            });
            var merged = [];
            parsed.forEach(function (e) {
                e.key = e.level + "|" + e.logger + "|" + e.msg + "|" + e.detail.join("\n");
                var last = merged[merged.length - 1];
                if (last && last.key === e.key) {
                    last.count++;
                    last.time = e.time;
                } else {
                    e.count = 1;
                    e.first = e.time;
                    e.kind = kind(e.level);
                    e.hay = (e.msg + " " + e.logger + " " + e.detail.join(" ")).toLowerCase();
                    merged.push(e);
                }
            });
            entries = merged.reverse();
        }

        // the whole file's counts, from the first part: what is loaded may be only its end
        function showCounts(counts) {
            var n = {error: counts.errors, warn: counts.warnings};
            root.querySelectorAll("[data-count]").forEach(function (el) {
                el.textContent = n[el.dataset.count].toLocaleString();
            });
        }

        function matches(e) {
            return (filter === "all" || e.kind === filter) && (!query || e.hay.indexOf(query) !== -1);
        }

        function el(tag, className, content) {
            var node = document.createElement(tag);
            if (className) {
                node.className = className;
            }
            if (content !== undefined) {
                node.textContent = content;
            }
            return node;
        }

        function entryNode(e) {
            var node = el("div", "lg-entry lg-" + e.kind);
            node.appendChild(icons[e.kind].cloneNode(true));
            var body = el("div", "lg-body");
            var meta = el("div", "lg-meta");
            meta.appendChild(el("span", "lg-time", e.time));
            var source = el("span", "lg-src", e.logger.substring(e.logger.lastIndexOf(".") + 1));
            source.title = e.logger;
            meta.appendChild(source);
            if (e.count > 1) {
                var repeated = el("span", "lg-rep", texts.repeated.replace("{0}", e.count.toLocaleString()));
                repeated.title = e.first + " - " + e.time;
                meta.appendChild(repeated);
            }
            body.appendChild(meta);
            body.appendChild(el("div", "lg-msg", e.msg));
            if (e.detail.length) {
                var details = el("details", "lg-detail");
                details.appendChild(el("summary", null, texts.details));
                details.appendChild(el("pre", null, e.detail.join("\n")));
                body.appendChild(details);
            }
            node.appendChild(body);
            return node;
        }

        function render() {
            var shownEntries = entries.filter(matches);
            var fragment = document.createDocumentFragment();
            shownEntries.slice(0, shown).forEach(function (e) {
                fragment.appendChild(entryNode(e));
            });
            list.replaceChildren(fragment);

            var moreLoaded = shownEntries.length > shown;
            older.hidden = !(moreLoaded || from > 0);
            older.disabled = loading;
            older.textContent = loading ? texts.loading : texts.older;

            if (shownEntries.length) {
                empty.hidden = true;
            } else if (from > 0 && !loading) {
                // nothing matches in what is loaded: the button loads more
                empty.hidden = false;
                empty.textContent = texts.noMatch;
            } else if (!loading) {
                empty.hidden = false;
                empty.textContent = entries.length ? texts.noMatch : texts.none;
            }
        }

        function failed(message) {
            loading = false;
            older.hidden = true;
            empty.hidden = false;
            empty.textContent = message;
        }

        function load() {
            loading = true;
            render();
            var end = from;
            fetch(root.dataset.api + (end > 0 ? "?end=" + end : ""), {
                credentials: "same-origin",
                headers: {Accept: "application/json"}
            }).then(function (response) {
                if (!response.ok) {
                    throw new Error(response.status);
                }
                return response.json();
            }).then(function (part) {
                // the file was started over (a restart or 10 MB) since the first part was read
                if (end > 0 && part.to < end) {
                    failed(texts.restarted);
                    return;
                }
                if (part.counts) {
                    showCounts(part.counts);
                }
                text = part.text + text;
                from = part.from;
                loading = false;
                parse();
                render();
            }).catch(function () {
                failed(texts.loadFailed);
            });
        }

        root.querySelector(".filter-chips").addEventListener("click", function (e) {
            var chip = e.target.closest(".filter-chip");
            if (!chip) {
                return;
            }
            root.querySelectorAll(".filter-chip").forEach(function (c) {
                c.setAttribute("aria-pressed", c === chip);
            });
            filter = chip.dataset.filter;
            shown = PAGE;
            render();
        });

        search.addEventListener("input", function () {
            query = search.value.trim().toLowerCase();
            shown = PAGE;
            render();
        });

        older.addEventListener("click", function () {
            if (entries.filter(matches).length > shown) {
                shown += PAGE;
                render();
            } else if (from > 0 && !loading) {
                shown += PAGE;
                load();
            }
        });

        load();
    });
})();
