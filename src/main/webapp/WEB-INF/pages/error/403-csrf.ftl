<#ftl output_format="HTML">
<#include "/WEB-INF/pages/macros/error_page.ftl"/>
<#assign pageTitle><@s.text name="403.csrf.title"/></#assign>
<@errorPage code=403 title=pageTitle>
    <p><@s.text name="403.csrf.body"/></p>
    <p><@s.text name="403.csrf.hint"/></p>
</@errorPage>
