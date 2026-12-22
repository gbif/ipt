<#ftl output_format="HTML">
<#include "/WEB-INF/pages/inc/header.ftl">
<title><@s.text name="title"/></title>
<#include "/WEB-INF/pages/inc/menu.ftl">
<#include "/WEB-INF/pages/macros/icon.ftl"/>
<link rel="stylesheet" href="${baseURL}/styles/portal-home.css">

<div class="container">
    <#include "/WEB-INF/pages/inc/action_alerts.ftl">
</div>

<main class="container ph-page">
    <#-- the installation name is the heading; without one (not registered yet), what the page lists -->
    <#assign iptName = (registeredIpt.name)!""/>
    <#if !iptName?has_content>
        <h1 class="ipt-page-title ph-title"><@s.text name="portal.home.title"/></h1>
    </#if>
    <#-- who runs this IPT (registration) and the totals of its public resources -->
    <#if registeredIpt?? || (totals.resources > 0)>
        <section class="ph-intro" aria-label="<@s.text name="portal.home.about"/>">
            <#if registeredIpt??>
                <#if iptName?has_content><h1 class="ipt-page-title">${iptName}</h1></#if>
                <#if (hostingOrganisation.name)?has_content>
                    <p class="ph-where"><@s.text name="portal.home.hostedBy"><@s.param><#if hostingOrganisationGbifUrl??><a href="${hostingOrganisationGbifUrl}">${hostingOrganisation.name}</a><#else>${hostingOrganisation.name}</#if></@s.param></@s.text></p>
                </#if>
                <#if iptDescriptionLead??>
                    <#-- the first line; "More" swaps it for the whole description (sanitized HTML) -->
                    <#if iptDescriptionFull??>
                        <div class="ph-lead" id="ph-lead">
                            <#-- the button stays outside the first line, which is hidden when the whole description shows -->
                            <p>${iptDescriptionLead}</p>
                            <div class="ph-lead-full" hidden>${iptDescriptionFull?no_esc}</div>
                            <button type="button" class="ph-lead-more" aria-expanded="false"
                                    data-less="<@s.text name="basic.showLess"/>"><@s.text name="basic.showMore"/></button>
                        </div>
                    <#else>
                        <p class="ph-lead">${iptDescriptionLead}</p>
                    </#if>
                </#if>
            </#if>
            <#-- the figures between two rules, the link to this IPT on GBIF.org at the end -->
            <div class="ph-facts">
                <#if (totals.resources > 0)>
                    <span><@s.text name="portal.home.count.all"><@s.param><b>${totals.resources?string.number}</b></@s.param></@s.text></span>
                    <span><@s.text name="portal.home.total.records"><@s.param><b>${totals.records?string.number}</b></@s.param></@s.text></span>
                    <#if (totals.onGbif > 0)>
                        <span><@s.text name="portal.home.total.onGbif"><@s.param><b>${totals.onGbif?string.number}</b></@s.param></@s.text></span>
                        <#-- papers citing any registered resource, each once; fetched daily -->
                        <#if citationsTotal??>
                            <span><@s.text name="portal.home.total.citations"><@s.param><b>${citationsTotal?string.number}</b></@s.param></@s.text></span>
                        </#if>
                    </#if>
                </#if>
                <#if registeredYear??>
                    <span><@s.text name="portal.home.registeredSince"><@s.param>${registeredYear?c}</@s.param></@s.text></span>
                </#if>
                <#if iptGbifUrl??>
                    <a class="ph-gbif" href="${iptGbifUrl}"><@s.text name="portal.home.ipt.onGbif"/> <@icon name="open_in_new"/></a>
                </#if>
            </div>
        </section>
    </#if>
    <#if (resourcesSize>0)>
        <div id="ph">
            <form class="ph-search" id="ph-search-form" role="search">
                <@icon name="search"/>
                <input type="search" id="ph-q" class="form-control" placeholder="<@s.text name="portal.home.search.placeholder"/>" aria-label="<@s.text name="portal.home.search.placeholder"/>" autocomplete="off">
            </form>

            <#-- one dropdown per filter (written by the script below, from /api/home-resources), then the chosen values as chips -->
            <div class="ph-filterbar" id="ph-filters" role="group" aria-label="<@s.text name="portal.home.filters"/>">
                <span class="ph-filterby"><@s.text name="portal.home.filterBy"/></span>
                <#list [["types", "portal.home.type"], ["organisations", "portal.home.organisation"], ["licences", "portal.resource.license"], ["updated", "portal.home.last.publication"]] as facet>
                    <div class="dropdown ph-facet" data-facet="${facet[0]}" hidden>
                        <button type="button" class="ph-fbtn" data-bs-toggle="dropdown" data-bs-auto-close="outside" aria-expanded="false">
                            <span><@s.text name="${facet[1]}"/></span><span class="ph-fcount"></span><@icon name="expand_more" class="ph-fchev"/>
                        </button>
                        <div class="dropdown-menu ph-fmenu"><div class="ph-values"></div></div>
                    </div>
                </#list>
                <div class="ph-chips" id="ph-chips"></div>
            </div>

            <p class="ph-count" id="ph-count" aria-live="polite"></p>
            <div class="ph-results" id="ph-results"></div>
            <nav class="ph-pager" id="ph-pager" aria-label="<@s.text name="portal.home.pages"/>"></nav>

            <p class="ph-machines">
                <a href="${baseURL}/rss.do"><@s.text name="portal.home.machines.rss"/></a>
                <a href="${baseURL}/dcat"><@s.text name="portal.home.machines.dcat"/></a>
                <a href="${baseURL}/inventory/dataset"><@s.text name="portal.home.machines.inventory"/></a>
            </p>
        </div>

        <#-- texts for the script; {0} and {1} are filled in there -->
        <template id="ph-texts">
            <span data-k="count"><@s.text name="portal.home.count"><@s.param>{0}</@s.param><@s.param>{1}</@s.param></@s.text></span>
            <span data-k="remove"><@s.text name="portal.home.filter.remove"><@s.param>{0}</@s.param></@s.text></span>
            <span data-k="clear"><@s.text name="portal.home.filter.clear"/></span>
            <span data-k="noMatch"><@s.text name="portal.home.noMatch"/></span>
            <span data-k="noMatchHint"><@s.text name="portal.home.noMatch.hint"/></span>
            <span data-k="error"><@s.text name="portal.home.error"/></span>
            <span data-k="name"><@s.text name="portal.home.name"/></span>
            <span data-k="organisation"><@s.text name="portal.home.organisation"/></span>
            <span data-k="type"><@s.text name="portal.home.type"/></span>
            <span data-k="licence"><@s.text name="portal.resource.license"/></span>
            <span data-k="recordsTitle"><@s.text name="portal.home.records"/></span>
            <span data-k="lastPublication"><@s.text name="portal.home.last.publication"/></span>
            <span data-k="previous"><@s.text name="pager.previous"/></span>
            <span data-k="next"><@s.text name="pager.next"/></span>
        </template>
    <#else>
        <div class="ph-empty">
            <h2><@s.text name="portal.home.empty.title"/></h2>
            <p><@s.text name="portal.home.empty.text"/></p>
            <#if managerRights!false>
                <p><@s.text name="portal.home.empty.manage"><@s.param>${baseURL}/manage/</@s.param></@s.text></p>
            </#if>
        </div>
    </#if>
</main>

<script>
    // the installation description: "More" shows all of it instead of the first line, "Less" goes back
    (function () {
        const lead = document.getElementById("ph-lead");
        if (!lead) return;
        const first = lead.querySelector("p"), full = lead.querySelector(".ph-lead-full"), button = lead.querySelector(".ph-lead-more");
        const more = button.textContent;
        button.addEventListener("click", function () {
            const open = full.hidden;
            full.hidden = !open;
            first.hidden = open;
            button.textContent = open ? button.dataset.less : more;
            button.setAttribute("aria-expanded", String(open));
        });
    })();
</script>
<#if (resourcesSize>0)>
<script>
    <#-- table and filters of /api/home-resources (HomeAction#search); the search, filters, sort and page are kept
         in the URL so a search can be shared -->
    (function () {
        const API = "${baseURL?js_string?no_esc}/api/home-resources";
        const RESOURCE = "${baseURL?js_string?no_esc}/resource?r=";
        const RECORDS_ANCHOR = "#anchor-dataRecords";
        const ICONS = "${baseURL?js_string?no_esc}/images/icons/material-icons.svg#";
        const PER_PAGE = 10;
        const FACETS = {types: "type", organisations: "organisation", licences: "licence", updated: "updated"};
        const SINGLE = {updated: true};

        const $ = id => document.getElementById(id);
        const T = {};
        $("ph-texts").content.querySelectorAll("[data-k]").forEach(el => T[el.dataset.k] = el.textContent.trim());
        const fmt = (s, ...args) => s.replace(/\{(\d)}/g, (m, i) => args[i] !== undefined ? args[i] : m);
        const esc = s => String(s == null ? "" : s).replace(/[&<>"']/g, c => ({"&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;"}[c]));
        const icon = name => '<svg class="material-icon" aria-hidden="true" focusable="false"><use href="' + ICONS + name + '"/></svg>';

        // the state, read from the URL
        const params = new URLSearchParams(location.search);
        // links from before 3.4 (the DataTables list): search=, and sort= with its column names
        const OLD_SORTS = {name: "title", lastModified: "published", lasPublished: "published", nextPublished: "published", subtype: "type"};
        if (OLD_SORTS[params.get("sort")]) params.set("sort", OLD_SORTS[params.get("sort")]);
        const state = {
            q: params.get("q") || params.get("search") || "",
            filters: {types: params.getAll("type"), organisations: params.getAll("organisation"), licences: params.getAll("licence"), updated: params.getAll("updated").slice(0, 1)},
            sort: ["published", "title", "organisation", "type", "licence", "records"].includes(params.get("sort")) ? params.get("sort") : "published",
            // asc or desc; empty for the column's own order (DEFAULT_ORDER)
            order: ["asc", "desc"].includes(params.get("order")) ? params.get("order") : "",
            page: Math.max(1, parseInt(params.get("page"), 10) || 1)
        };
        let last = null, controller = null, labels = {};

        function writeUrl() {
            const p = new URLSearchParams();
            if (state.q) p.set("q", state.q);
            Object.keys(FACETS).forEach(f => state.filters[f].forEach(v => p.append(FACETS[f], v)));
            if (state.sort !== "published") p.set("sort", state.sort);
            if (state.order) p.set("order", state.order);
            if (state.page > 1) p.set("page", state.page);
            const query = p.toString();
            history.replaceState(null, "", location.pathname + (query ? "?" + query : ""));
        }

        function load() {
            writeUrl();
            const p = new URLSearchParams();
            if (state.q) p.set("q", state.q);
            Object.keys(FACETS).forEach(f => state.filters[f].forEach(v => p.append(FACETS[f], v)));
            p.set("sort", state.sort);
            if (state.order) p.set("order", state.order);
            p.set("offset", (state.page - 1) * PER_PAGE);
            p.set("limit", PER_PAGE);
            if (controller) controller.abort();
            controller = new AbortController();
            $("ph-results").setAttribute("aria-busy", "true");
            fetch(API + "?" + p, {headers: {"Accept": "application/json"}, signal: controller.signal})
                .then(r => { if (!r.ok) throw new Error(r.status); return r.json(); })
                .then(data => {
                    // past the last page (e.g. a shared link to a page that no longer exists): show the last one
                    const pages = Math.max(1, Math.ceil(data.matched / PER_PAGE));
                    if (state.page > pages) { state.page = pages; load(); return; }
                    last = data;
                    render();
                })
                .catch(e => {
                    if (e.name === "AbortError") return;
                    $("ph-results").removeAttribute("aria-busy");
                    $("ph-results").innerHTML = '<div class="ph-empty"><p>' + esc(T.error) + '</p></div>';
                });
        }

        // a text with the search string marked, escaped
        function hl(text) {
            const s = String(text == null ? "" : text), q = state.q.trim();
            if (!q) return esc(s);
            const lower = s.toLowerCase(), ql = q.toLowerCase();
            let out = "", i = 0, j;
            while ((j = lower.indexOf(ql, i)) !== -1) {
                out += esc(s.slice(i, j)) + '<mark class="ph-mark">' + esc(s.slice(j, j + q.length)) + "</mark>";
                i = j + q.length;
            }
            return out + esc(s.slice(i));
        }

        function renderFacets() {
            labels = {};
            // the values are written again, so a value that had the focus (keyboard) gets it back
            const focused = document.activeElement && document.activeElement.closest(".ph-values") ? document.activeElement : null;
            document.querySelectorAll(".ph-facet").forEach(box => {
                const f = box.dataset.facet, values = last.facets[f] || [];
                // the button turns light green with the number of chosen values when the filter is in use
                const chosen = state.filters[f].length;
                box.querySelector(".ph-fbtn").classList.toggle("ph-on", chosen > 0);
                box.querySelector(".ph-fcount").textContent = chosen ? " \u00b7 " + chosen : "";
                labels[f] = {};
                values.forEach(v => labels[f][v.value] = v.label);
                // a filter with a single value would only repeat the total, so it shows from two values on (the
                // values are those of all public resources, not just the matching ones); one that's in use always
                // shows, so it can be cleared; the last publication filter always has its three periods
                box.hidden = !SINGLE[f] && values.length < 2 && !state.filters[f].length;
                const type = SINGLE[f] ? "radio" : "checkbox";
                box.querySelector(".ph-values").innerHTML = values.map(v => {
                    const on = state.filters[f].includes(v.value);
                    return '<label class="' + (!v.count && !on ? "ph-zero" : "") + '"><input class="form-check-input" type="' + type + '" name="ph-' + f + '" value="' + esc(v.value) + '"' + (on ? " checked" : "") + '>'
                        + '<span>' + esc(v.label) + '</span><span class="ph-n">' + v.count + '</span></label>';
                }).join("");
            });
            if (focused) {
                const again = document.querySelector('.ph-values input[name="' + CSS.escape(focused.name) + '"][value="' + CSS.escape(focused.value) + '"]');
                if (again) again.focus();
            }
            // without any filter to show (each would have a single value), no "Filter by" either
            document.querySelector(".ph-filterby").hidden = !document.querySelector(".ph-facet:not([hidden])");
        }

        function renderChips() {
            const chips = [];
            Object.keys(FACETS).forEach(f => state.filters[f].forEach(v => chips.push({f: f, v: v, label: (labels[f] || {})[v] || v})));
            if (state.q) chips.push({f: "q", v: "", label: "“" + state.q + "”"});
            $("ph-chips").innerHTML = chips.map(c => '<span class="ph-chip">' + esc(c.label)
                + '<button type="button" data-f="' + esc(c.f) + '" data-v="' + esc(c.v) + '" aria-label="' + esc(fmt(T.remove, c.label)) + '">' + icon("close") + '</button></span>').join("")
                + (chips.length > 1 ? '<button type="button" class="ph-chip-clear" data-f="all">' + esc(T.clear) + '</button>' : "");
        }

        // the columns that sort the table; a first click sorts in the column's own order (texts A to Z, most records,
        // most recently published first), a second one the other way
        const SORTS = {title: "name", organisation: "organisation", type: "type", licence: "licence", records: "recordsTitle", published: "lastPublication"};
        const DEFAULT_ORDER = {title: "asc", organisation: "asc", type: "asc", licence: "asc", records: "desc", published: "desc"};
        const orderOf = sort => state.sort === sort ? (state.order || DEFAULT_ORDER[sort]) : null;

        function th(key, cls) {
            if (!Object.values(SORTS).includes(key)) return '<th scope="col"' + (cls ? ' class="' + cls + '"' : "") + '>' + esc(T[key]) + '</th>';
            const sort = Object.keys(SORTS).find(k => SORTS[k] === key), order = orderOf(sort);
            return '<th scope="col"' + (cls ? ' class="' + cls + '"' : "") + (order ? ' aria-sort="' + (order === "asc" ? "ascending" : "descending") + '"' : "")
                + '><button type="button" class="ph-sort' + (order ? " ph-on" : "") + '" data-sort="' + sort + '">' + esc(T[key])
                + icon(!order ? "unfold_more" : order === "asc" ? "expand_less" : "expand_more") + '</button></th>';
        }

        function logo(item, url) {
            // without a logo the space stays empty, so the names still line up
            return item.logoUrl
                ? '<a class="ph-logo" href="' + esc(url) + '" tabindex="-1" aria-hidden="true"><img src="' + esc(item.logoUrl) + '" alt="" loading="lazy"></a>'
                : "";
        }

        function renderTable(items) {
            return '<div class="list-table-box table-responsive"><table class="list-table ph-table"><thead><tr><td class="ph-logo-col"></td>'
                + th("name") + th("organisation") + th("type") + th("licence") + th("recordsTitle", "ph-num") + th("lastPublication", "ph-num") + '</tr></thead><tbody>'
                + items.map(item => {
                    const url = RESOURCE + encodeURIComponent(item.shortname);
                    return '<tr><td class="ph-logo-col">' + logo(item, url) + '</td>'
                        + '<td class="ph-name"><a href="' + esc(url) + '">' + hl(item.title) + '</a></td>'
                        + '<td>' + hl(item.organisation || "") + '</td>'
                        + '<td>' + (item.typeLabel ? '<span class="type-pill type-' + esc(item.type) + '">' + esc(item.typeLabel) + '</span>' : "") + '</td>'
                        + '<td class="text-nowrap">' + esc(item.licenceLabel || "") + '</td>'
                        // the record count links to the resource page's Data records section
                        + '<td class="ph-num ph-recs">' + (item.metadataOnly ? "\u2014" : '<a class="ph-records" href="' + esc(url + RECORDS_ANCHOR) + '">' + esc(item.recordsLabel) + '</a>') + '</td>'
                        + '<td class="ph-num" title="' + esc(item.lastPublishedTime || "") + '">' + esc(item.lastPublished || "") + '</td></tr>';
                }).join("")
                + '</tbody></table></div>';
        }

        function renderPager() {
            const pages = Math.ceil(last.matched / PER_PAGE), cur = state.page;
            if (pages <= 1) { $("ph-pager").innerHTML = ""; return; }
            // first, last, and two either side of the current page
            const shown = [];
            for (let i = 1; i <= pages; i++) if (i === 1 || i === pages || Math.abs(i - cur) <= 2) shown.push(i);
            let html = '<button type="button" data-p="' + (cur - 1) + '"' + (cur === 1 ? " disabled" : "") + '>' + esc(T.previous) + '</button>';
            shown.forEach((p, k) => {
                if (k && p - shown[k - 1] > 1) html += '<span class="ph-gap" aria-hidden="true">…</span>';
                html += '<button type="button" data-p="' + p + '"' + (p === cur ? ' aria-current="page"' : "") + '>' + p + '</button>';
            });
            html += '<button type="button" data-p="' + (cur + 1) + '"' + (cur === pages ? " disabled" : "") + '>' + esc(T.next) + '</button>';
            $("ph-pager").innerHTML = html;
        }

        function render() {
            renderFacets();
            renderChips();
            // the total is in the figures at the top of the page, so only a narrowed list is counted here: "Resources: 12 of 551"
            const filtered = state.q || Object.keys(FACETS).some(f => state.filters[f].length);
            $("ph-count").innerHTML = filtered ? fmt(esc(T.count), "<b>" + last.matched + "</b>", last.total) : "";
            $("ph-results").removeAttribute("aria-busy");
            // the table is written again, so a column heading that had the focus (keyboard) gets it back
            const sortFocused = document.activeElement && document.activeElement.dataset ? document.activeElement.dataset.sort : null;
            $("ph-results").innerHTML = !last.items.length
                ? '<div class="ph-empty"><h3>' + esc(T.noMatch) + '</h3><p>' + esc(T.noMatchHint) + '</p></div>'
                : renderTable(last.items);
            if (sortFocused) {
                const again = $("ph-results").querySelector('button[data-sort="' + sortFocused + '"]');
                if (again) again.focus();
            }
            renderPager();
        }

        // events
        $("ph-q").value = state.q;

        let typing = null;
        $("ph-q").addEventListener("input", () => {
            clearTimeout(typing);
            typing = setTimeout(() => { state.q = $("ph-q").value.trim(); state.page = 1; load(); }, 250);
        });
        $("ph-search-form").addEventListener("submit", e => {
            e.preventDefault();
            clearTimeout(typing);
            state.q = $("ph-q").value.trim(); state.page = 1; load();
        });
        // a sortable column heading sorts the table by that column, or the other way round
        $("ph-results").addEventListener("click", e => {
            const b = e.target.closest("button[data-sort]");
            if (!b) return;
            const sort = b.dataset.sort, current = orderOf(sort);
            // the column in use turns around; another column starts in its own order
            const order = !current ? DEFAULT_ORDER[sort] : current === "asc" ? "desc" : "asc";
            state.sort = sort;
            state.order = order === DEFAULT_ORDER[sort] ? "" : order;
            state.page = 1; load();
        });
        $("ph-filters").addEventListener("change", e => {
            const input = e.target, f = input.closest(".ph-facet") && input.closest(".ph-facet").dataset.facet;
            if (!f) return;
            if (SINGLE[f]) state.filters[f] = input.checked ? [input.value] : [];
            else state.filters[f] = input.checked ? state.filters[f].concat(input.value) : state.filters[f].filter(v => v !== input.value);
            state.page = 1; load();
        });
        // a second click on the chosen radio button clears it
        $("ph-filters").addEventListener("click", e => {
            const input = e.target;
            if (input.type === "radio" && input.checked && state.filters.updated.includes(input.value) && input.dataset.was === "1") {
                input.checked = false; state.filters.updated = []; state.page = 1; load();
            }
        });
        $("ph-filters").addEventListener("pointerdown", e => {
            const label = e.target.closest("label"), radio = label && label.querySelector("input[type=radio]");
            if (radio) radio.dataset.was = radio.checked ? "1" : "0";
        });
        $("ph-chips").addEventListener("click", e => {
            const b = e.target.closest("button[data-f]");
            if (!b) return;
            const f = b.dataset.f;
            if (f === "all") { Object.keys(FACETS).forEach(k => state.filters[k] = []); state.q = ""; $("ph-q").value = ""; }
            else if (f === "q") { state.q = ""; $("ph-q").value = ""; }
            else state.filters[f] = state.filters[f].filter(v => v !== b.dataset.v);
            state.page = 1; load();
        });
        $("ph-pager").addEventListener("click", e => {
            const b = e.target.closest("button[data-p]");
            if (!b || b.disabled) return;
            state.page = parseInt(b.dataset.p, 10);
            load();
            $("ph").scrollIntoView({behavior: "smooth", block: "start"});
        });

        // a logo that doesn't load (gone, or blocked by its site) leaves the space empty, as for no logo
        $("ph-results").addEventListener("error", e => {
            const img = e.target;
            if (img.tagName === "IMG" && img.parentElement.classList.contains("ph-logo")) img.parentElement.remove();
        }, true);

        load();
    })();
</script>
</#if>

<#include "/WEB-INF/pages/inc/footer.ftl">
