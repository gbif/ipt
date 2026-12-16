<#ftl output_format="HTML">
<#-- The shared layout of the error pages (400, 401, 403, 404, 405, 410, 500), as in the UI kit: one open column with
     "Error <code>" above the title, the explanation, the ways out as buttons, and a short hint under them.
     code: the HTTP status shown above the title
     title: the page title, already translated
     menu: the navbar item to highlight ("manage" on manager pages)
     area: where the main button leads: "home" (the IPT home page), "manage" (Manage Resources) or "admin" (Administration)
     login: true on pages a login can fix; logged-out visitors then get Log in as the main button
     hint: optional markup for the small line under the buttons (what else to try)
     The nested content is the explanation. -->
<#macro errorPage code title menu="" area="home" login=false hint="">
    <#include "/WEB-INF/pages/macros/icon.ftl"/>
    <#include "/WEB-INF/pages/inc/header.ftl"/>
    <link rel="stylesheet" href="${baseURL}/styles/page-heading.css">
    <title>${title}</title>
    <#if menu?has_content><#assign currentMenu = menu/></#if>
    <#include "/WEB-INF/pages/inc/menu.ftl"/>

    <#assign loggedIn = (Session.curr_user)??/>

    <div class="container px-0">
        <#include "/WEB-INF/pages/inc/action_alerts_warnings.ftl">
        <#include "/WEB-INF/pages/inc/action_alerts_errors.ftl">
    </div>

    <main class="container main-content-container ep-page">
        <div class="ep-col">
            <div class="ipt-label ep-code"><@s.text name="basic.error"/> ${code}</div>
            <h1 class="ipt-page-title ep-title">${title}</h1>

            <div class="ep-body">
                <#nested>
            </div>

            <div class="ep-acts">
                <#-- one filled button: Log in when a login can fix it, else the way back to the area -->
                <#assign loginFirst = login && !loggedIn/>
                <#if loginFirst>
                    <a href="${baseURL}/login.do" class="btn btn-gbif-primary"><@s.text name="login.submit"/></a>
                </#if>
                <#assign mainClass><#if loginFirst>btn-outline-secondary<#else>btn-gbif-primary</#if></#assign>
                <#if area == "manage">
                    <a href="${baseURL}/manage/" class="btn ${mainClass}"><@s.text name="menu.manage"/></a>
                <#elseif area == "admin">
                    <a href="${baseURL}/admin/" class="btn ${mainClass}"><@s.text name="menu.admin"/></a>
                <#else>
                    <a href="${baseURL}/" class="btn ${mainClass}"><@s.text name="menu.home"/></a>
                </#if>
                <#-- only when there is a page to go back to -->
                <button type="button" class="btn btn-outline-secondary ep-back" hidden><@s.text name="button.back"/></button>
            </div>

            <#if hint?has_content>
                <p class="ep-hint">${hint}</p>
            </#if>
        </div>
    </main>

    <script>
        (function () {
            var back = document.querySelector(".ep-back");
            if (back && window.history.length > 1) {
                back.hidden = false;
                back.addEventListener("click", function () { window.history.back(); });
            }
        })();
    </script>

    <#include "/WEB-INF/pages/inc/footer.ftl"/>
</#macro>
