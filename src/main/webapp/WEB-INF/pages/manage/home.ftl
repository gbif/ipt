<#ftl output_format="HTML">
<#include "/WEB-INF/pages/inc/header.ftl">
<title><@s.text name="title"/></title>
<#assign currentMenu = "manage"/>
<#include "/WEB-INF/pages/inc/menu.ftl">
<#include "/WEB-INF/pages/macros/forms.ftl"/>
<#include "/WEB-INF/pages/macros/popover.ftl">
<#include "/WEB-INF/pages/macros/icon.ftl"/>
<script src="${baseURL}/js/dataTables/dataTables-3.1.5.min.js"></script>
<script src="${baseURL}/js/dataTables/dataTables.responsive-4.1.1.min.js"></script>
<link rel="stylesheet" href="${baseURL}/styles/select2/select2-4.0.13.min.css">
<link rel="stylesheet" href="${baseURL}/styles/select2/select2-bootstrap4.min.css">
<link rel="stylesheet" href="${baseURL}/styles/select2-ipt.css">
<script src="${baseURL}/js/select2/select2-4.0.13.full.min.js"></script>
<link rel="stylesheet" href="${baseURL}/styles/manage-home.css">

<script>
    <#-- the table: the server-side DataTable of /manager-api/resources, with an organisation filter next to the search.
         Columns are in the order ResourceDataTableViewManagerImpl#toDatatableResourceManageView writes them -->
    $(document).ready(function () {
        const SEARCH_PARAM = "search", SORT_PARAM = "sort", ORDER_PARAM = "order", PAGE_PARAM = "page", ORG_PARAM = "organisation";
        var columnIndexName = {0: "name", 1: "status", 2: "organisation", 3: "type", 4: "records", 5: "lastPublished", 6: "nextPublished", 7: "lastModified"};
        var columnNameIndex = {};
        Object.keys(columnIndexName).forEach(function (i) { columnNameIndex[columnIndexName[i]] = Number(i); });

        var urlParams = new URLSearchParams(window.location.search);
        var searchParam = urlParams.get(SEARCH_PARAM) || "";
        var sortParam = columnNameIndex[urlParams.get(SORT_PARAM)] !== undefined ? columnNameIndex[urlParams.get(SORT_PARAM)] : 7;
        var orderParam = urlParams.get(ORDER_PARAM) === "asc" ? "asc" : "desc";
        var rawPageParam = urlParams.get(PAGE_PARAM);
        var start = rawPageParam && rawPageParam > 0 ? (rawPageParam - 1) * 10 : 0;
        var organisation = $("#mh-organisation").length ? (urlParams.get(ORG_PARAM) || "") : "";
        $("#mh-organisation").val(organisation);
        if ($("#mh-organisation").val() === null) { organisation = ""; $("#mh-organisation").val(""); }

        function updateUrl(changes) {
            if (!history.pushState) return;
            var params = new URLSearchParams(window.location.search);
            Object.keys(changes).forEach(function (k) { changes[k] ? params.set(k, changes[k]) : params.delete(k); });
            var query = params.toString();
            history.replaceState(null, "", window.location.pathname + (query ? "?" + query : ""));
        }

        $.fn.dataTable.Responsive.breakpoints.push(
            {name: 'desktop', width: Infinity},
            {name: 'tablet-l', width: 1200},
            {name: 'tablet-p', width: 992},
            {name: 'mobile-l', width: 768},
            {name: 'mobile-p', width: 320}
        );

        var dt = $('#rtable').DataTable({
            ajax: {
                url: '${baseURL}/manager-api/resources',
                type: 'POST',
                // DataTables sends its own XMLHttpRequest, not $.ajax, so csrf.js doesn't add the CSRF header
                headers: window.IPT_CSRF && IPT_CSRF.token() ? {[IPT_CSRF.header]: IPT_CSRF.token()} : {},
                data: function (d) {
                    d.organisation = organisation;
                }
            },
            responsive: true,
            processing: true,
            serverSide: true,
            displayStart: start,
            pageLength: 10,
            lengthChange: false,
            // the search and the organisation filter in one row, the narrowed count under it, the pager under the table
            layout: {
                top2: ["search", document.getElementById("mh-toolbar")].filter(Boolean),
                top: document.getElementById("mh-count"),
                topStart: null,
                topEnd: null,
                bottomStart: null,
                bottomEnd: null,
                bottom: {paging: {firstLast: false}}
            },
            language: {
                emptyTable: "<@s.text name="manage.home.resources.none"/><#if (organisations?size>0)><div class=\"mt-2\"><a href=\"${baseURL}/manage/create.do\"><@s.text name="manage.home.createFirst"/></a></div></#if>",
                zeroRecords: "<@s.text name="dataTables.sZeroRecords.resources"/>",
                info: "<@s.text name="dataTables.sInfo"/>",
                infoEmpty: "<@s.text name="dataTables.sInfoEmpty"/>",
                infoFiltered: "<@s.text name="dataTables.sInfoFiltered"/>",
                search: "",
                searchPlaceholder: "<@s.text name="manage.mapping.filter"/>",
                paginate: {
                    next: "<@s.text name="pager.next"/>",
                    previous: "<@s.text name="pager.previous"/>"
                }
            },
            columns: [
                {title: "<@s.text name="manage.home.resource"/>", className: "all text-break mh-name"},
                {title: "<@s.text name="manage.home.status"/>", className: "all mh-status"},
                {title: "<@s.text name="manage.home.organisation"/>", className: "desktop", visible: ${showOrganisationColumn?c}},
                {title: "<@s.text name="manage.home.type"/>", className: "desktop tablet-l"},
                {title: "<@s.text name="portal.home.records"/>", searchable: false, className: "dt-right desktop tablet-l", orderSequence: ["desc", "asc"]},
                {title: "<@s.text name="manage.home.last.publication"/>", searchable: false, className: "desktop tablet-l tablet-p", orderSequence: ["desc", "asc"]},
                {title: "<@s.text name="manage.home.next.publication"/>", searchable: false, className: "desktop mh-next"},
                {title: "<@s.text name="manage.home.last.modified"/>", searchable: false, visible: false}
            ],
            order: [[sortParam, orderParam]],
            search: {search: searchParam}
        });

        // under the title: all the resources this user manages, whatever the filters ("Resources you have rights to
        // manage: 15"); above the table, only while the search or organisation leaves some out: "Resources: 3 of 15"
        // (no counted nouns, so no plural forms to translate)
        var texts = {}, allResources = null;
        document.getElementById("mh-texts").content.querySelectorAll("[data-k]").forEach(function (el) { texts[el.dataset.k] = el.innerHTML.trim(); });
        function showCounts(info) {
            if (allResources !== null) {
                document.getElementById("mh-total").innerHTML = texts.total.replace("{0}", "<b>" + allResources + "</b>");
            }
            var count = document.getElementById("mh-count");
            count.innerHTML = allResources !== null && info.recordsDisplay < allResources
                ? texts.count.replace("{0}", "<b>" + info.recordsDisplay + "</b>").replace("{1}", allResources)
                : "";
        }
        dt.on("draw", function () {
            var info = dt.page.info();
            // the table's total is that of the chosen organisation; without one chosen it is everything
            if (!organisation) allResources = info.recordsTotal;
            if (allResources === null) {
                // opened with an organisation in the URL: ask once for the total of all organisations
                $.ajax({
                    url: "${baseURL}/manager-api/resources",
                    type: "POST",
                    data: {draw: 1, start: 0, length: 1, organisation: ""},
                    dataType: "json"
                }).done(function (data) {
                    // the legacy DataTables names the server answers with
                    allResources = data.iTotalRecords;
                    showCounts(dt.page.info());
                });
            }
            showCounts(info);
        });

        // as the other organisation selects (e.g. the overview's publishing organisation): a search from 15 options
        $("#mh-organisation").select2({
            language: {
                noResults: function () {
                    return '${selectNoResultsFound}';
                }
            },
            width: "resolve",
            dropdownAutoWidth: true,
            minimumResultsForSearch: 15,
            theme: 'bootstrap4'
        });

        $("#mh-organisation").on("change", function () {
            organisation = $(this).val();
            updateUrl({[ORG_PARAM]: organisation, [PAGE_PARAM]: null});
            dt.page(0).ajax.reload();
        });

        // page, search and sort in the URL
        dt.on('page.dt', function () {
            updateUrl({[PAGE_PARAM]: dt.page() > 0 ? dt.page() + 1 : null});
        });
        dt.on('search.dt order.dt', function () {
            var params = new URLSearchParams(window.location.search);
            updateUrl({
                [SEARCH_PARAM]: dt.search(),
                [SORT_PARAM]: columnIndexName[dt.order()[0][0]] || "name",
                [ORDER_PARAM]: dt.order()[0][1],
                [PAGE_PARAM]: params.get(PAGE_PARAM) ? 1 : null
            });
        });
    });
</script>

<div class="container">
    <#include "/WEB-INF/pages/inc/action_alerts.ftl">
</div>

<main class="container mh-page">
    <#-- heading: breadcrumb, title and the number of resources, Create new on the right -->
    <div class="mh-head">
        <div class="mh-head-text">
            <nav aria-label="breadcrumb">
                <ol class="breadcrumb mh-crumbs">
                    <li class="breadcrumb-item"><a href="${baseURL}/"><@s.text name="breadcrumb.home"/></a></li>
                    <li class="breadcrumb-item active" aria-current="page"><@s.text name="menu.manage"/></li>
                </ol>
            </nav>
            <h1 class="ipt-page-title"><@s.text name="menu.manage"/></h1>
            <p class="mh-total" id="mh-total"></p>
            <#if (organisations?size==0)>
                <p class="mh-forbidden"><@s.text name="manage.resource.create.forbidden"/></p>
            </#if>
        </div>
        <#if (organisations?size>0)>
            <a id="mh-create" href="${baseURL}/manage/create.do" class="btn btn-gbif-solid mh-create"><@icon name="add"/><@s.text name="button.create.new"/></a>
        </#if>
    </div>

    <#-- the narrowed count and the organisation filter are moved around the table by DataTables -->
    <p id="mh-count" class="mh-count" aria-live="polite"></p>
    <#if (resourceOrganisations?size > 1)>
        <div id="mh-toolbar" class="mh-toolbar">
            <select id="mh-organisation" class="form-select mh-organisation-filter" aria-label="<@s.text name="manage.home.organisation"/>">
                <option value=""><@s.text name="manage.home.organisation.all"/></option>
                <#list resourceOrganisations as key, name>
                    <option value="${key}">${name}</option>
                </#list>
            </select>
        </div>
    </#if>
    <div class="resource-table">
        <table class="display dataTable resourcesTable mh-table" id="rtable"></table>
    </div>
    <template id="mh-texts">
        <span data-k="total"><@s.text name="manage.home.count"><@s.param>{0}</@s.param></@s.text></span>
        <span data-k="count"><@s.text name="portal.home.count"><@s.param>{0}</@s.param><@s.param>{1}</@s.param></@s.text></span>
    </template>
</main>

<#include "/WEB-INF/pages/inc/footer.ftl">
