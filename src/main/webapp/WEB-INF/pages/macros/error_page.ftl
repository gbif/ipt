<#ftl output_format="HTML">
<#-- The shared layout of the error pages (400, 401, 403, 404, 405, 410, 500): left heading with "Error <code>" above
     the title, a way out in the heading, and the explanation below.
     code: the HTTP status shown above the title
     title: the page title, already translated
     menu: the navbar item to highlight ("manage" on manager pages)
     area: where the main button leads: "home" (the IPT home page), "manage" (Manage Resources) or "admin" (Administration)
     login: true on pages a login can fix; logged-out visitors then get Log in as the main button
     The nested content is the explanation. -->
<#macro errorPage code title menu="" area="home" login=false>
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

    <div class="container-fluid bg-body border-bottom">
        <div class="container bg-body border rounded-2 mb-4">
            <div class="container my-3 p-3 ov-head ov-head-left">
                <div class="ov-grow">
                    <div class="fs-smaller text-discreet"><@s.text name="basic.error"/> ${code}</div>
                    <h1 class="pb-2 mb-0 pt-2 text-gbif-header fs-4 fw-normal">${title}</h1>
                </div>

                <div class="ov-acts">
                    <#if login && !loggedIn>
                        <a href="${baseURL}/login.do" class="btn btn-sm btn-outline-gbif-primary top-button"><@s.text name="login.submit"/></a>
                    </#if>
                    <#assign mainClass><#if login && !loggedIn>btn-outline-secondary<#else>btn-outline-gbif-primary</#if></#assign>
                    <#if area == "manage">
                        <a href="${baseURL}/manage/" class="btn btn-sm ${mainClass} top-button"><@s.text name="menu.manage"/></a>
                    <#elseif area == "admin">
                        <a href="${baseURL}/admin/" class="btn btn-sm ${mainClass} top-button"><@s.text name="menu.admin"/></a>
                    <#else>
                        <a href="${baseURL}/" class="btn btn-sm ${mainClass} top-button"><@s.text name="menu.home"/></a>
                    </#if>
                    <#-- only when there is a page to go back to -->
                    <button type="button" class="btn btn-sm btn-outline-secondary top-button ep-back" hidden><@s.text name="button.back"/></button>
                </div>
            </div>
        </div>
    </div>

    <main class="container main-content-container mb-5">
        <div class="my-3 ep-body">
            <#nested>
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
