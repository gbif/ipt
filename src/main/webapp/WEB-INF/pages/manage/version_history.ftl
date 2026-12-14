<#ftl output_format="HTML">
<#-- @ftlvariable name="" type="org.gbif.ipt.action.manage.VersionHistoryAction" -->
<#include "/WEB-INF/pages/macros/icon.ftl"/>
<#include "/WEB-INF/pages/inc/header.ftl">
<link rel="stylesheet" href="${baseURL}/styles/page-heading.css">
<link rel="stylesheet" href="${baseURL}/styles/overview.css">
<title><@s.text name="manage.overview.publication.version"><@s.param>${versionString}</@s.param></@s.text></title>
<#assign currentMenu = "manage"/>
<#include "/WEB-INF/pages/inc/menu.ftl">

<#-- prepare() answers 404 for a missing or unknown version, so the version is always there -->
<#assign history = resource.findVersionHistory(version)/>
<#assign visibility = (history.publicationStatus!"PRIVATE")?lower_case/>
<#-- back to the version on the resource page, where the Edit link is -->
<#assign backUrl = "${baseURL}/resource?r=${resource.shortname}&v=${versionString}#versions"/>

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
                            <li class="breadcrumb-item"><a href="${baseURL}/manage/"><@s.text name="breadcrumb.manage"/></a></li>
                            <li class="breadcrumb-item ov-crumb-resource"><a href="${baseURL}/manage/resource.do?r=${resource.shortname}" title="${resource.title!resource.shortname}">${resource.title!resource.shortname}</a></li>
                            <li class="breadcrumb-item active" aria-current="page"><@s.text name="breadcrumb.manage.overview.version"/></li>
                        </ol>
                    </nav>
                </div>

                <h1 class="pb-2 mb-0 pt-2 text-gbif-header fs-4 fw-normal"><@s.text name="manage.overview.publication.version"><@s.param>${versionString}</@s.param></@s.text></h1>

                <div class="ov-meta">
                    <span class="text-nowrap text-discreet fs-smaller-2 status-pill main-status-pill status-${visibility}">
                        <#if visibility == "public" || visibility == "private">
                            <@icon name="radio_button_unchecked" class="fs-smaller-2"/>
                        <#else>
                            <@icon name="circle" class="fs-smaller-2"/>
                        </#if>
                        <span><@s.text name="manage.home.visible.${visibility}"/></span>
                    </span>
                    <#if history.released??>
                        <span><@s.text name="manage.overview.published.released"/> ${history.released?date?string.medium}</span>
                    </#if>
                    <#if !resource.schemaIdentifier??>
                        <span><@s.text name="portal.home.records"/>: ${history.recordsPublished}</span>
                    </#if>
                    <#if history.doi?? && history.status! == "PUBLIC">
                        <span>DOI <a href="${history.doi.getUrl()}">${history.doi.getDoiName()}</a></span>
                    </#if>
                </div>
            </div>

            <div class="ov-acts">
                <button type="submit" id="save" name="save" value="save" form="history" class="btn btn-sm btn-gbif-solid top-button"><@icon name="save"/> <@s.text name="button.save"/></button>
                <a href="${backUrl}" class="btn btn-sm btn-outline-secondary top-button"><@s.text name="button.back"/></a>
            </div>
        </div>
    </div>
</div>

<main class="container main-content-container mb-5">
    <div class="my-3">
        <section class="ov-card">
            <div class="ov-ch"><h2><@s.text name="portal.home.summary"/></h2></div>
            <p class="ov-sub"><@s.text name="manage.history.summary.help"/></p>
            <form id="history" action="history.do" method="post">
                <input type="hidden" name="r" value="${resource.shortname}"/>
                <input type="hidden" name="v" value="${versionString}"/>
                <label for="summary" class="visually-hidden"><@s.text name="portal.home.summary"/></label>
                <#-- a refused save (e.g. the HTML filter) comes back here: show why under the box -->
                <textarea id="summary" name="summary" class="form-control<#if (fieldErrors.summary)?has_content> is-invalid</#if>" rows="6">${history.changeSummary!}</textarea>
                <@s.fielderror cssClass="invalid-feedback d-block list-unstyled my-1" fieldName="summary"/>
            </form>
            <#if history.modifiedBy??>
                <p class="ov-sub mt-2 mb-0"><@s.text name="portal.home.modifiedBy"/>: ${history.modifiedBy.name!history.modifiedBy.email}</p>
            </#if>
        </section>
    </div>
</main>

<#include "/WEB-INF/pages/inc/footer.ftl">
