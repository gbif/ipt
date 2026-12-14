<#ftl output_format="HTML">
<#include "/WEB-INF/pages/macros/error_page.ftl"/>
<#assign pageTitle><@s.text name="405.title"/></#assign>
<@errorPage code=405 title=pageTitle>
    <p><@s.text name="405.body"/></p>
    <p><@s.text name="405.hint"/></p>
</@errorPage>
