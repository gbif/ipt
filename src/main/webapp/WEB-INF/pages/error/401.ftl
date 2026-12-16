<#ftl output_format="HTML">
<#include "/WEB-INF/pages/macros/error_page.ftl"/>
<#assign pageTitle><@s.text name="401.title"/></#assign>
<#assign pageHint><@s.text name="401.hint"><@s.param>${baseURL}/login.do</@s.param></@s.text></#assign>
<@errorPage code=401 title=pageTitle login=true hint=pageHint>
    <p><@s.text name="401.body"/></p>
</@errorPage>
