<#ftl output_format="HTML">
<#include "/WEB-INF/pages/macros/error_page.ftl"/>
<#assign pageTitle><@s.text name="error.title"/></#assign>
<#-- the exception and its stack can hold paths, class names and data: admins only -->
<#assign pageHint><#if !adminRights><@s.text name="error.public.hint"><@s.param>${.now?string("yyyy-MM-dd HH:mm:ss XXX")}</@s.param></@s.text></#if></#assign>
<@errorPage code=500 title=pageTitle hint=pageHint>
    <#if adminRights>
        <p><@s.text name="error.body"/></p>
        <#assign exceptionMessage><@s.property value="%{exception.message}"/></#assign>
        <#if exceptionMessage?has_content><pre>${exceptionMessage}</pre></#if>
        <p><a href="${baseURL}/admin/logs.do"><@s.text name="error.view.logs"/></a></p>
        <p><@s.text name="error.report"/></p>
        <details>
            <summary><@s.text name="error.details.title"/></summary>
            <pre class="mt-2"><@s.property value="%{exceptionStack}"/></pre>
        </details>
    <#else>
        <p><@s.text name="error.body.public"/></p>
    </#if>
</@errorPage>
