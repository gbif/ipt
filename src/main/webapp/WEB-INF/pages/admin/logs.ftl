<#ftl output_format="HTML">
<#-- @ftlvariable name="" type="org.gbif.ipt.action.admin.LogsAction" -->
<#include "/WEB-INF/pages/inc/header.ftl">
<link rel="stylesheet" href="${baseURL}/styles/page-heading.css">
<link rel="stylesheet" href="${baseURL}/styles/overview.css">
<link rel="stylesheet" href="${baseURL}/styles/extensions.css">
<link rel="stylesheet" href="${baseURL}/styles/logs.css">
<script src="${baseURL}/js/logs.js"></script>
<title><@s.text name="admin.home.manageLogs"/></title>
<#assign currentMenu = "admin"/>
<#include "/WEB-INF/pages/inc/menu.ftl">
<#include "/WEB-INF/pages/macros/icon.ftl"/>

<div class="container px-0">
    <#include "/WEB-INF/pages/inc/action_alerts.ftl">
</div>

<div class="container-fluid bg-body border-bottom">
    <div class="container bg-body border rounded-2 mb-4">
        <div class="container my-3 p-3 ov-head ov-head-left">
            <div class="ov-grow">
                <div class="fs-smaller">
                    <nav style="--bs-breadcrumb-divider: url(&#34;data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='8' height='8'%3E%3Cpath d='M2.5 0L1 1.5 3.5 4 1 6.5 2.5 8l4-4-4-4z' fill='currentColor'/%3E%3C/svg%3E&#34;);" aria-label="breadcrumb">
                        <ol class="breadcrumb mb-0">
                            <li class="breadcrumb-item"><a href="${baseURL}/admin/"><@s.text name="breadcrumb.admin"/></a></li>
                            <li class="breadcrumb-item"><@s.text name="breadcrumb.admin.logs"/></li>
                        </ol>
                    </nav>
                </div>

                <h1 class="pb-2 mb-0 pt-2 text-gbif-header fs-4 fw-normal">
                    <@s.text name="admin.home.manageLogs"/>
                </h1>
            </div>
            <div class="ov-acts">
                <#-- the files are under a long list of messages -->
                <a href="#lg-files" class="btn btn-sm btn-outline-secondary top-button"><@icon name="download" class="me-1"/><@s.text name="admin.logs.files"/></a>
                <a href="${baseURL}/admin/" class="btn btn-sm btn-outline-secondary top-button">
                    <@s.text name="button.back"/>
                </a>
            </div>
        </div>
    </div>
</div>

<div class="container-fluid bg-body">
    <div class="container main-content-container">
        <main class="pt-2 pb-5">
            <#-- the admin log's warnings and errors, read by js/logs.js from /admin-api/log.do: entries newest first, the
                 same message repeated in a row shown once, stack traces folded -->
            <section id="lg" class="ext-section" data-api="${baseURL}/admin-api/log.do">
                <div class="ext-sec-head">
                    <h2><@s.text name="admin.logs.messages"/></h2>
                    <span><@s.text name="admin.logs.intro"/></span>
                </div>
                <div class="ext-toolbar">
                    <div class="ex-chips" role="group">
                        <button type="button" class="ex-chip on" data-filter="all"><@s.text name="admin.extensions.filter.all"/></button>
                        <button type="button" class="ex-chip" data-filter="error"><@s.text name="admin.logs.errors"/>: <span data-count="error">0</span></button>
                        <button type="button" class="ex-chip" data-filter="warn"><@s.text name="admin.logs.warnings"/>: <span data-count="warn">0</span></button>
                    </div>
                    <input type="search" id="lg-q" class="form-control form-control-sm" placeholder="<@s.text name='admin.logs.search'/>" aria-label="<@s.text name='admin.logs.search'/>" autocomplete="off">
                </div>
                <div id="lg-list" class="lg-list"></div>
                <div id="lg-empty" class="ex-empty" role="status"><@s.text name="admin.logs.loading"/></div>
                <div class="lg-foot">
                    <button type="button" id="lg-older" class="btn btn-sm btn-outline-secondary" hidden><@s.text name="admin.logs.older"/></button>
                </div>
            </section>

            <#-- the files: the current admin and debug logs and the older ones they rolled into -->
            <section id="lg-files" class="ext-section">
                <div class="ext-sec-head">
                    <h2><@s.text name="admin.logs.files"/></h2>
                    <span><@s.text name="admin.logs.files.intro"/></span>
                </div>
                <#if logFiles?has_content>
                    <div class="table-responsive">
                        <table class="ov-table lg-files">
                            <thead>
                            <tr>
                                <th><@s.text name="admin.logs.col.file"/></th>
                                <th><@s.text name="admin.logs.col.changed"/></th>
                                <th class="ov-num"><@s.text name="admin.logs.col.size"/></th>
                            </tr>
                            </thead>
                            <tbody>
                            <#-- grouped by what they hold: the admin log's files, then the debug log's; in each the current file first, then the
                                 older ones it rolled into, newest first -->
                            <#list ["admin", "debug"] as kind>
                                <#assign kindFiles = logFiles?filter(f -> f.kind == kind)/>
                                <#if kindFiles?has_content>
                                    <tr class="ov-grp"><td colspan="3"><#if kind == "admin"><@s.text name="admin.logs.file.admin"/><#else><@s.text name="admin.logs.file.debug"/></#if></td></tr>
                                    <#list kindFiles as f>
                                        <tr>
                                            <td>
                                                <a href="${baseURL}/admin/logfile.do?log=${f.name?url}" download="${f.name}" class="lg-name"><@icon name="download" class="me-1"/>${f.name}</a>
                                            </td>
                                            <td class="text-nowrap">${f.modified?datetime?string("yyyy-MM-dd HH:mm")}</td>
                                            <td class="ov-num text-nowrap">${f.size}</td>
                                        </tr>
                                    </#list>
                                </#if>
                            </#list>
                            </tbody>
                        </table>
                    </div>
                </#if>
            </section>
        </main>
    </div>
</div>

<template id="lg-texts">
    <span data-k="none"><@s.text name="admin.logs.none"/></span>
    <span data-k="noMatch"><@s.text name="admin.logs.noMatch"/></span>
    <span data-k="loadFailed"><@s.text name="admin.logs.loadFailed"/></span>
    <span data-k="restarted"><@s.text name="admin.logs.restarted"/></span>
    <span data-k="loading"><@s.text name="admin.logs.loading"/></span>
    <span data-k="older"><@s.text name="admin.logs.older"/></span>
    <span data-k="details"><@s.text name="admin.logs.details"/></span>
    <span data-k="repeated"><@s.text name="admin.logs.repeated"/></span>
</template>
<template id="lg-icons">
    <span data-k="error"><@icon name="error" class="alert-red-2"/></span>
    <span data-k="warn"><@icon name="warning" class="alert-orange-2"/></span>
    <span data-k="other"><@icon name="info_outlined" class="text-discreet"/></span>
</template>

<#include "/WEB-INF/pages/inc/footer.ftl">
