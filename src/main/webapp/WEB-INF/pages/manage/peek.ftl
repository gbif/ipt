<#setting url_escaping_charset="UTF-8">

<#-- 400/404 of the source preview; the mapping preview reports them in report. Without any of them, nor a
     preview, the action didn't run: RequireManagerInterceptor returned a 400 (no r parameter) or a 404 (unknown
     resource) -->
<#if badRequestBody?? || notFoundBody??>
    <div class="alert alert-danger fs-smaller-2" role="alert"><#if badRequestBody??>${badRequestBody}<#if badRequestHint??> ${badRequestHint}</#if><#else>${notFoundBody}</#if></div>
<#elseif !report?? && !peek??>
    <div class="alert alert-danger fs-smaller-2" role="alert">
        <#if (Parameters.r!"")?trim?has_content><@s.text name="manage.404.body"/><#else><@s.text name="manage.400.body"/> <@s.text name="manage.400.hint"/></#if>
    </div>
</#if>

<#if report??>
    <div id="preview-report" class="fs-smaller-2">
        <#if report.completed>
            <#if !report.hasException() >
                <div class="alert alert-success" role="alert">
                    <@s.text name='mapping.preview.success'/>
                </div>
            <#else>
                <div class="alert alert-danger" role="alert">
                    <@s.text name='mapping.preview.failed'/>
                </div>
            </#if>
        </#if>

        <h6 class="text-gbif-header">
            <@s.text name='manage.report.logMessage'/>
        </h6>
        <ul class="simple">
            <#list report.messages as msg>
                <li>${msg.message} <span class="small">${msg.date?time?string}</span></li>
            </#list>
        </ul>

        <#if cfg.debug() && report.hasException()>
            <br/>
            <h6 class="text-gbif-header">
                <@s.text name='manage.report.exception'/>: ${report.exceptionMessage!}
            </h6>
            <ul class="simple">
                <#list report.exceptionStacktrace as msg>
                    <li>${msg}</li>
                </#list>
            </ul>
        </#if>
    </div>
</#if>

<div class="table-responsive peek-table-wrapper">
    <table class="peek-table simple table table-sm table-borderless fs-smaller-2">
        <#if columns?has_content>
            <thead>
                <tr>
                    <#list columns as col><th>${col}</th></#list>
                </tr>
            </thead>
        </#if>

        <#list peek![] as row><#if row??>
            <tr<#if (row_index % 2) == 0> class="even"<#else> class="odd"</#if>>
                <#list row as col><td>${(col)!("<em>null</em>"?no_esc)}</td></#list>
            </tr>
        </#if></#list>
    </table>
</div>
