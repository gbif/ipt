<#-- @ftlvariable name="" type="org.gbif.ipt.action.manage.OverviewAction" -->
<#include "/WEB-INF/pages/macros/icon.ftl"/>
<#include "/WEB-INF/pages/macros/dialog.ftl"/>
<#-- a publish confirmation (jConfirmAction): the version as the question, the version on the button -->
<#macro publishConfirm cls textKey agreement=false>
        <#local noData = action.noDataPublication>
        <#-- the overview's orange banner on top of the question; icon markup has double quotes, hence js_string -->
        <#local noDataBanner><#if noData?has_content><div class="ov-banner warn compact mb-3"><@icon name="warning" class="ov-ic"/><div class="ov-grow"><@s.text name="manage.overview.publishing.${noData}"><@s.param>${resource.recordsPublished?string.number}</@s.param></@s.text></div></div></#if></#local>
        $('.${cls}').jConfirmAction({titleQuestion: "<@s.text name='manage.overview.confirm.publish.title'><@s.param>${resource.nextVersionPlainString}</@s.param></@s.text>", question: "${noDataBanner?markup_string?js_string?no_esc}<#if outdatedExtensions><@s.text name='manage.overview.publishing.outdatedExtensions'/><br><br></#if><@s.text name=textKey><@s.param>${resourceVisibility}</@s.param><@s.param>${resourceVisibility}</@s.param></@s.text>", yesAnswer: "<@s.text name='manage.overview.publishVersion'><@s.param>${resource.nextVersionPlainString}</@s.param></@s.text>", cancelAnswer: "<@s.text name='button.cancel'/>", summary: "<@s.text name='manage.overview.publishing.doi.summary.placeholder'/>",<#if agreement> checkboxText: "<@s.text name='manage.overview.confirm.publish.doiAgreement'/>",</#if> buttonType: "primary", tone: "${noData?has_content?then('warn', 'info')}", icon: "upload"});
</#macro>
<#macro dwcaValidator>
    <#if (resource.recordsPublished>0)>
        <a href="https://tools.gbif.org/dwca-validator/?archiveUrl=${baseURL}/archive.do?r=${resource.shortname}" title="<@s.text name="manage.overview.publishing.validator"/>" target="_blank" class="icon icon-validate">
            <@icon name="check" class="text-gbif-success"/>
        </a>
    </#if>
</#macro>

<#macro nextDoiButtonTD>
    <#-- the button of the DOI dialog: reserves, deletes or reserves a new DOI. The organisation with a DOI account must exist,
         the mandatory metadata must be filled in, and the user must have registration rights -->
    <#if resource.identifierStatus == "UNRESERVED">
        <form id="doiForm" action='resource-reserveDoi.do' method='post' class="m-0">
            <input name="r" type="hidden" value="${resource.shortname}"/>
            <@s.submit cssClass="btn btn-sm btn-gbif-solid" name="reserveDoi" key="button.reserve" disabled="${missingBasicMetadata?string}"/>
        </form>
    <#elseif resource.identifierStatus == "PUBLIC_PENDING_PUBLICATION">
        <form id="doiForm" action='resource-deleteDoi.do' method='post' class="m-0">
            <input name="r" type="hidden" value="${resource.shortname}"/>
            <@s.submit cssClass="btn btn-sm btn-danger" name="deleteDoi" key="button.delete" disabled="${missingBasicMetadata?string}"/>
        </form>
    <#elseif resource.identifierStatus == "PUBLIC" && resource.isAlreadyAssignedDoi() >
        <form id="doiForm" action='resource-reserveDoi.do' method='post' class="m-0">
            <input name="r" type="hidden" value="${resource.shortname}"/>
            <@s.submit cssClass="btn btn-sm btn-gbif-solid" name="reserveDoi" key="button.reserve.new" disabled="${missingBasicMetadata?string}"/>
        </form>
    </#if>
</#macro>

<#macro description text maxLength>
    <#if (text?length>maxLength)>
        ${(text)?substring(0,maxLength)}...
    <#else>
        ${(text)}
    </#if>
</#macro>

<!-- The short form of the license for display in the versions table -->
<#macro shortLicense licenseUrl="">
    <#if licenseUrl?contains("creativecommons.org/publicdomain/zero/1.0")>
        CC0 1.0
    <#elseif licenseUrl?contains("creativecommons.org/licenses/by/4.0")>
        CC-BY 4.0
    <#elseif licenseUrl?contains("creativecommons.org/licenses/by-nc/4.0")>
        CC-BY-NC 4.0
    <#elseif licenseUrl?contains("http://www.opendatacommons.org/licenses/pddl/1.0")>
        ODC PDDL 1.0
    <#elseif licenseUrl?contains("http://www.opendatacommons.org/licenses/by/1.0")>
        ODC-By 1.0
    <#elseif licenseUrl?has_content>
        <@s.text name='manage.overview.noGBIFLicense'/>
    <#else>
        <@s.text name='manage.overview.published.licenseNotSet'/>
    </#if>
</#macro>
<#include "/WEB-INF/pages/inc/header.ftl">
<title><@s.text name="manage.overview.title"/>: ${resource.title!resource.shortname}</title>

<style>
    :root {
        /* the shrunk navbar (57px) and the resource bar (52px) stay on top while scrolling;
           sections and the sidebar keep clear of them */
        --ov-bars-height: 109px;
        --navbar-height: calc(var(--ov-bars-height) + 16px);
    }

    .section {
        scroll-margin-top: var(--navbar-height);
    }
</style>

<script src="${baseURL}/js/jconfirmation.jquery.js"></script>
<link rel="stylesheet" href="${baseURL}/styles/select2/select2-4.0.13.min.css">
<link rel="stylesheet" href="${baseURL}/styles/select2/select2-bootstrap4.min.css">
<link rel="stylesheet" href="${baseURL}/styles/select2-ipt.css">
<link rel="stylesheet" href="${baseURL}/styles/overview.css">
<script src="${baseURL}/js/select2/select2-4.0.13.full.min.js"></script>
<script src="${baseURL}/js/scrollspy.js"></script>

<#assign currentLocale = .vars["locale"]!"en"/>

<#-- what js/overview.js needs from the page -->
<#assign iconWarning><@icon name="warning" class="alert-orange-2 fs-bigger-2 me-2"/></#assign>
<#assign iconCheck><@icon name="check" class="text-gbif-success"/></#assign>
<#assign iconError><@icon name="error" class="text-gbif-danger"/></#assign>
<#function jsText key><#return action.getText(key)?js_string></#function>
<#-- registration dialog: {0} in the replace texts is filled in by js/overview.js -->
<#assign regTitle><@s.text name="manage.overview.confirm.registration.title"><@s.param>${resource.shortname}</@s.param></@s.text></#assign>
<#assign regReplaceTitle><@s.text name="manage.overview.confirm.replace.title"><@s.param>${resource.shortname}</@s.param></@s.text></#assign>
<#assign regBlockedTitle><@s.text name="manage.overview.confirm.registration.blocked.title"><@s.param>${resource.shortname}</@s.param></@s.text></#assign>
<#-- a Camtrap DP names the dataset by its GBIF.org address in the related identifiers -->
<#assign regIdentifiersSuffix = (resource.dataPackage && resource.coreType! == "camtrap-dp")?then(".camtrap", "")>
<#assign regReplaceText><@s.text name="manage.overview.confirm.replace.text" + regIdentifiersSuffix><@s.param>{0}</@s.param><@s.param>{1}</@s.param><@s.param>{2}</@s.param></@s.text></#assign>
<#assign regChecksMissing><@s.text name="manage.overview.sharing.checks.missing"><@s.param>{0}</@s.param><@s.param>{1}</@s.param></@s.text></#assign>
<#assign regConnects><@s.text name="manage.overview.sharing.check.identifiers.connects"><@s.param>{0}</@s.param></@s.text></#assign>
<#assign regReady><@icon name="check_circle" class="text-gbif-success"/> <@s.text name="manage.overview.sharing.checks.ready"/></#assign>
<#assign regReadyUnchecked><@icon name="warning" class="ov-unchecked"/> <@s.text name="manage.overview.sharing.checks.readyUnchecked"/></#assign>
<#assign regIconCheck><@icon name="check"/></#assign>
<#assign regIconClose><@icon name="close"/></#assign>
<#assign regIconWarning><@icon name="warning"/></#assign>
<#assign regReplaceInstallation><@s.text name="manage.overview.confirm.replace.installation"><@s.param>{0}</@s.param></@s.text></#assign>
<script>
    window.IPT_OVERVIEW = {
        baseURL: "${baseURL?js_string?no_esc}",
        portalUrl: "${cfg.portalUrl?js_string?no_esc}",
        shortname: "${resource.shortname?js_string?no_esc}",
        resourceKey: "${((resource.key?string)!"")?js_string?no_esc}",
        overviewUrl: "${baseURL?js_string?no_esc}/manage/resource.do?r=${resource.shortname?url?js_string?no_esc}",
        locale: "${currentLocale?js_string?no_esc}",
        usableSpace: ${usableSpace?c},
        sourceNames: [<#list resource.sources as source>"${source.name?js_string?no_esc}"<#sep>, </#sep></#list>],
        text: {
            add: "${jsText("button.add")?no_esc}",
            connect: "${jsText("button.connect")?no_esc}",
            error: "${jsText("basic.error")?no_esc}",
            none: "${jsText("manage.overview.metadata.none")?no_esc}",
            noResults: "${selectNoResultsFound?markup_string?js_string?no_esc}",
            reportShow: "${jsText("manage.overview.published.report.show")?no_esc}",
            reportHide: "${jsText("manage.overview.published.report.hide")?no_esc}",
            networksLoadFailed: "${jsText("manage.overview.networks.loadFailed")?no_esc}",
            networksSelect: "${jsText("manage.overview.networks.select")?no_esc}",
            managersSelect: "${jsText("manage.overview.resource.managers.select")?no_esc}",
            moreWarnings: "${jsText("alerts.more.warnings")?no_esc}",
            sourceCreated: "${jsText("manage.overview.source.created")?no_esc}",
            sourcesCreated: "${jsText("manage.overview.sources.created")?no_esc}",
            fileNameInvalid: "${jsText("manage.overview.source.file.name.invalid")?no_esc}",
            fileTooBig: "${jsText("manage.overview.source.file.too.big")?no_esc}",
            sameName: "${jsText("manage.resource.addSource.sameName.confirm")?no_esc}",
            processingFile: "${jsText("manage.resource.addSource.processingFile")?no_esc}",
            uploadTooLarge: "${jsText("manage.resource.addSource.tooLarge")?no_esc}",
            uploadInterrupted: "${jsText("manage.resource.addSource.interrupted")?no_esc}"
        },
        registration: {
            title: "${regTitle?markup_string?js_string?no_esc}",
            text: "${jsText("manage.overview.confirm.registration.text")?no_esc}",
            agreement: "${jsText("manage.overview.confirm.registration.agreement")?no_esc}",
            register: "${jsText("button.register")?no_esc}",
            replaceTitle: "${regReplaceTitle?markup_string?js_string?no_esc}",
            replaceText: "${regReplaceText?markup_string?js_string?no_esc}",
            replaceInstallation: "${regReplaceInstallation?markup_string?js_string?no_esc}",
            replaceEffect: "${jsText("manage.overview.confirm.replace.effect")?no_esc}",
            replace: "${jsText("manage.overview.confirm.replace.button")?no_esc}",
            blockedTitle: "${regBlockedTitle?markup_string?js_string?no_esc}",
            blockedHint: "${jsText("manage.overview.confirm.registration.blocked.hint")?no_esc}",
            unavailable: "${jsText("manage.overview.confirm.registration.unavailable" + regIdentifiersSuffix)?no_esc}",
            unavailableHint: "${jsText("manage.overview.confirm.registration.unavailable.hint")?no_esc}",
            <#-- the identifiers row of the registration checklist (overview_sharing.ftl) -->
            checksMissing: "${regChecksMissing?markup_string?js_string?no_esc}",
            checksReady: "${regReady?markup_string?js_string?no_esc}",
            checksReadyUnchecked: "${regReadyUnchecked?markup_string?js_string?no_esc}",
            registerBlocked: "${jsText("manage.overview.sharing.registerBlocked")?no_esc}",
            identifiersConnects: "${regConnects?markup_string?js_string?no_esc}",
            identifiersUnavailable: "${jsText("manage.overview.sharing.check.identifiers.unavailable")?no_esc}",
            iconCheck: "${regIconCheck?markup_string?js_string?no_esc}",
            iconClose: "${regIconClose?markup_string?js_string?no_esc}",
            iconWarning: "${regIconWarning?markup_string?js_string?no_esc}",
            <#-- DwC-DP: the GBIF dataset type is chosen in the dialog -->
            select: <#if resource.isDwcDp()>{
                label: "${jsText("manage.overview.registration.datasetType")?no_esc}",
                placeholder: "${jsText("manage.overview.registration.datasetType.select")?no_esc}",
                target: "#dwcDpDatasetType",
                options: [<#list action.getDwcDpRegistrationDatasetTypes() as datasetType>{value: "${datasetType.name()}", label: "${jsText("portal.resource.type." + datasetType.name()?lower_case?replace("_", ""))?no_esc}"}<#sep>, </#sep></#list>]
            }<#else>null</#if>
        },
        icons: {
            warning: "${iconWarning?markup_string?js_string?no_esc}",
            check: "${iconCheck?markup_string?js_string?no_esc}",
            error: "${iconError?markup_string?js_string?no_esc}"
        }
    };
</script>
<script src="${baseURL}/js/overview.js"></script>

<script>
    // set up in the page rather than in js/overview.js: they are mostly texts
    $(document).ready(function(){
        <#if action.isNextVisibilityPrivate()>
            <#assign resourceVisibility="private" />
        <#elseif action.isNextVisibilityPublic() || resource.status=="DELETED">
            <#assign resourceVisibility="public" />
        </#if>

        // confirmations (IPT.confirm via jConfirmAction): the question as the title, verbs on the buttons; {0} in a title is the clicked element's data-name
        <#assign cancelText><@s.text name="button.cancel"/></#assign>
        <@publishConfirm cls="confirmPublish" textKey="manage.overview.publishing.confirm"/>
        <@publishConfirm cls="confirmPublishMinorVersion" textKey="manage.overview.publishing.doi.minorVersion.confirm"/>
        <@publishConfirm cls="confirmPublishMajorVersion" textKey="manage.overview.publishing.doi.majorVersion.confirm" agreement=true/>
        <@publishConfirm cls="confirmPublishMajorVersionWithoutDOI" textKey="manage.overview.publishing.withoutDoi.majorVersion.confirm"/>

        $('.confirmDeletionFromIptOnly').jConfirmAction({titleQuestion: "<@s.text name='manage.overview.confirm.delete.title'><@s.param>${resource.shortname}</@s.param></@s.text>", question: "<#if resource.isAlreadyAssignedDoi()><@s.text name='manage.resource.delete.confirm.doi'/><#else><@s.text name='manage.overview.confirm.delete.text'/></#if>", yesAnswer: "<@s.text name='button.delete'/>", cancelAnswer: "${cancelText}"});
        $('.confirmUndeletion').jConfirmAction({titleQuestion: "<@s.text name='manage.overview.confirm.undelete.title'><@s.param>${resource.shortname}</@s.param></@s.text>", question: "<@s.text name='manage.overview.confirm.undelete.text'/>", yesAnswer: "<@s.text name='button.undelete'/>", cancelAnswer: "${cancelText}", buttonType: "primary", tone: "info", icon: "autorenew"});

        // replacing metadata from a file asks first; the upload dialog closes so the question isn't stacked on it
        $("#emlReplace, #datapackageMetadataReplace").on("click", function () {
            if (!$(this).attr("jconfirmed")) {
                $("#metadata-modal").modal("hide");
            }
        }).jConfirmAction({titleQuestion: "<@s.text name='manage.overview.confirm.metadata.replace.title'/>", question: "<@s.text name='manage.overview.confirm.metadata.replace'/>", yesAnswer: "<@s.text name='button.replace'/>", cancelAnswer: "${cancelText}", buttonType: "primary", tone: "warn"});

        $('.delete-unused-source').jConfirmAction({titleQuestion: "<@s.text name='manage.overview.confirm.source.delete.title'/>", question: "<@s.text name='manage.overview.confirm.source.delete.unused'/>", yesAnswer: "<@s.text name='button.delete'/>", cancelAnswer: "${cancelText}"});
        $('.delete-phylogeny').jConfirmAction({titleQuestion: "<@s.text name='manage.overview.phylogenies.delete.confirm'/>", question: "", yesAnswer: "<@s.text name='button.delete'/>", cancelAnswer: "${cancelText}"});

        $("#add-phylogeny-button").on('click', function (e) {
            e.preventDefault();
            $("#phylogeny-modal").modal('show');
        });

        // same file name rule as for source files, checked again on the server
        const PHYLOGENY_FILE_NAMES = /^[\w.\-\s()]+$/;
        const PHYLOGENY_EXTENSIONS = ["nwk", "newick", "nhx", "tre", "tree", "trees", "treefile", "nex", "nexus", "nxs", "xml", "phyloxml"];
        const PHYLOGENY_RESERVED_NAMES = ["eml.xml", "meta.xml"];

        $("#phylogeny-file-input").on('change', function () {
            var file = this.files.length > 0 ? this.files[0] : null;
            var error = null;
            if (file) {
                // the server stores the name trimmed
                var name = file.name.trim();
                var extension = name.lastIndexOf('.') > -1 ? name.substring(name.lastIndexOf('.') + 1).toLowerCase() : "";
                if (!PHYLOGENY_FILE_NAMES.test(name)) {
                    error = `<@s.text name='manage.overview.source.file.name.invalid'/>`;
                } else if (PHYLOGENY_RESERVED_NAMES.includes(name.toLowerCase())) {
                    error = `<@s.text name='manage.overview.phylogenies.file.name.reserved'/>`;
                } else if (!PHYLOGENY_EXTENSIONS.includes(extension)) {
                    error = `<@s.text name='manage.overview.phylogenies.file.extension.invalid'/>`;
                } else if (file.size === 0) {
                    error = `<@s.text name='manage.overview.phylogenies.file.empty'/>`;
                }
            }
            $("#phylogeny-file-error").text(error || "").prop("hidden", error === null);
            $("#phylogeny-upload-button").prop("disabled", error !== null);
        });
        $('.delete-source').jConfirmAction({titleQuestion: "<@s.text name='manage.overview.confirm.source.delete.title'/>", question: "<@s.text name='manage.overview.confirm.source.delete.text'/>", yesAnswer: "<@s.text name='button.delete'/>", cancelAnswer: "${cancelText}"});
        $('.delete-all-mappings').jConfirmAction({titleQuestion: "<@s.text name='manage.overview.confirm.mappings.deleteAll.title'/>", question: "<@s.text name='manage.overview.confirm.mappings.deleteAll.text'/>", yesAnswer: "<@s.text name='button.delete'/>", cancelAnswer: "${cancelText}"});
        $('.delete-all-sources').jConfirmAction({titleQuestion: "<@s.text name='manage.overview.confirm.sources.deleteAll.title'/>", question: "<#if resource.hasAnyMapping()><@s.text name='manage.overview.confirm.sources.deleteAll.text'/><#else><@s.text name='manage.overview.confirm.sources.deleteAll.textNoMappings'/></#if>", yesAnswer: "<@s.text name='button.delete'/>", cancelAnswer: "${cancelText}"});
        $('.delete-mapping').jConfirmAction({titleQuestion: "<@s.text name='manage.overview.confirm.mapping.delete.title'/>", question: "<@s.text name='manage.overview.confirm.mapping.delete.text'/>", yesAnswer: "<@s.text name='button.delete'/>", cancelAnswer: "${cancelText}"});
        $('.delete-core-mapping').jConfirmAction({titleQuestion: "<@s.text name='manage.overview.confirm.mapping.delete.title'/>", question: "<@s.text name='manage.overview.confirm.mapping.delete.core'/>", yesAnswer: "<@s.text name='button.delete'/>", cancelAnswer: "${cancelText}"});
    });
</script>

<#assign currentMenu = "manage"/>
<#assign currentPage = "overview"/>
<#-- a resource with a DOI or registered with GBIF can be changed only by users with registration rights -->
<#assign disableRegistrationRights = (resource.isAlreadyAssignedDoi() || resource.status == "REGISTERED")
    && !currentUser.hasRegistrationRights()>
<#include "/WEB-INF/pages/inc/menu.ftl">
<#include "/WEB-INF/pages/macros/forms.ftl"/>
<#include "/WEB-INF/pages/macros/popover.ftl"/>
<#assign metadataType = "metadata"/>
<#assign isDataPackage = resource.isDataPackage()/>
<#assign isColDp = resource.coreType?has_content && resource.coreType == "coldp"/>

<#include "/WEB-INF/pages/manage/overview_status.ftl"/>
<#assign publishLabel><@s.text name="manage.overview.publishVersion"><@s.param>${nextVersion}</@s.param></@s.text></#assign>
<#assign publishLabel = publishLabel?markup_string>

    <#-- messages from the last action and loading problems: above the heading, as wide as its box -->
    <div class="container px-0 ov-alerts">
        <#include "/WEB-INF/pages/inc/action_alerts.ftl">

        <#-- problems the IPT worked around when loading the resource, e.g. unreadable metadata: they stay until fixed -->
        <#list resource.loadNotices?filter(n -> n.needsAttention) as n>
            <div class="alert alert-warning d-flex" role="status">
                <div class="me-3">
                    <@icon name="warning" class="alert-orange-2 fs-bigger-2 me-2"/>
                </div>
                <div class="overflow-x-hidden pt-1">
                    <@s.text name=n.textKey><@s.param>${n.detail}</@s.param></@s.text>
                </div>
            </div>
        </#list>

        <#-- page state, at the top: only when something stops publishing; versions and changes are in the Publication card -->
        <#if isDeleted>
            <div id="overview-status" class="ov-banner del" role="status">
                <@icon name="cancel" class="ov-ic text-discreet"/>
                <div class="ov-grow">
                    <h2><@s.text name="manage.overview.banner.deleted.title"/></h2>
                    <div class="ov-text"><#if resource.isAlreadyAssignedDoi()><@s.text name="manage.resource.status.intro.deleted"/><#else><@s.text name="manage.overview.banner.deleted.text"/></#if></div>
                </div>
                <#if !disableRegistrationRights>
                    <button type="button" class="btn btn-sm btn-gbif-solid proxy-button-undelete-resource"><@s.text name="button.undelete"/></button>
                </#if>
            </div>
        <#elseif publishBlockers?has_content>
            <div id="overview-status" class="ov-banner bad" role="status">
                <@icon name="error" class="ov-ic alert-red-2"/>
                <div class="ov-grow">
                    <h2><#if isPublished><@s.text name="manage.overview.banner.blocked.title"><@s.param>${nextVersion}</@s.param></@s.text><#else><@s.text name="manage.overview.banner.blocked.titleFirst"/></#if></h2>
                    <ul class="ov-text">
                        <#list publishBlockers as b>
                            <li>${b.text}${b.detail}<#if b.href?has_content> <a href="${b.href}" class="${b.linkClass}">${b.linkText} →</a></#if></li>
                        </#list>
                    </ul>
                </div>
            </div>
        <#elseif usesAutoPublishing && autoPublicationSuspendedForThisResource>
            <div id="overview-status" class="ov-banner bad" role="status">
                <@icon name="error" class="ov-ic alert-red-2"/>
                <div class="ov-grow">
                    <h2><@s.text name="manage.overview.banner.suspended.title"/></h2>
                    <div class="ov-text"><@s.text name="manage.overview.banner.suspended.text"/></div>
                </div>
                <#if report??><a href="#anchor-publish" class="btn btn-sm btn-outline-secondary ov-show-report"><@s.text name="manage.overview.published.report.show"/></a></#if>
            </div>
        </#if>

        <div id="sources-created-successfully-info" class="alert alert-success alert-dismissible fade show d-flex" role="alert" style="display: none !important;">
            <div class="me-3">
                <@icon name="check_circle" class="alert-green-2 fs-bigger-2 me-2"/>
            </div>
            <div class="overflow-x-hidden pt-1 message">
            </div>
            <button type="button" class="btn-close" data-bs-dismiss="alert" aria-label="Close"></button>
        </div>
    </div>

    <#-- the heading every IPT page has: in a box; what it is, then what you can do with it -->
    <div class="container-fluid border-bottom">
        <div class="container bg-body border rounded-2 mb-4">
            <div class="container my-3 p-3 ov-head ov-head-left">
                <div class="ov-grow">
                    <div class="fs-smaller">
                        <nav style="--bs-breadcrumb-divider: url(&#34;data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='8' height='8'%3E%3Cpath d='M2.5 0L1 1.5 3.5 4 1 6.5 2.5 8l4-4-4-4z' fill='currentColor'/%3E%3C/svg%3E&#34;);" aria-label="breadcrumb">
                            <ol class="breadcrumb mb-0">
                                <li class="breadcrumb-item"><a href="${baseURL}/manage/"><@s.text name="breadcrumb.manage"/></a></li>
                                <li class="breadcrumb-item active" aria-current="page"><@s.text name="breadcrumb.manage.overview"/></li>
                            </ol>
                        </nav>
                    </div>
                    <h1 property="dc:title" class="rtitle pb-2 mb-0 pt-2 text-gbif-header fs-4 fw-normal">${resource.title!resource.shortname}</h1>
                    <div class="ov-meta">
                        <span class="fs-smaller-2 text-nowrap type-pill dt-content-link dt-content-pill type-${resourceTypeLowerCase}"<#if installedSchemaVersion?has_content> title="<@s.text name="manage.overview.schemaVersion"/>"</#if>><@s.text name="portal.resource.type.${resourceTypeLowerCase}"/><#if installedSchemaVersion?has_content> &middot; ${installedSchemaVersion}</#if></span>
                        <#if resourceSubtypeLowerCase?has_content>
                            <span class="fs-smaller-2 text-nowrap subtype-pill dt-content-link dt-content-pill type-${resourceSubtypeLowerCase}"><@s.text name="portal.resource.subtype.${resourceSubtypeLowerCase}"/></span>
                        </#if>
                        <#-- visibility now, and what it becomes on the next publication (the Visibility card explains and can cancel it) -->
                        <span class="text-nowrap text-discreet fs-smaller-2 status-pill main-status-pill status-${resource.status!?lower_case}"<#if isStatusPending> title="<@s.text name='manage.overview.changed.publication.status.republication'/>"</#if>>
                            <#if resource.status == "PUBLIC" || resource.status == "PRIVATE">
                                <@icon name="radio_button_unchecked" class="fs-smaller-2"/>
                            <#else>
                                <@icon name="circle" class="fs-smaller-2"/>
                            </#if>
                            <span><@s.text name="manage.home.visible.${resource.status!?lower_case}"/></span>
                            <#if isStatusPending>
                                <@icon name="arrow_forward" class="fs-smaller-2"/>
                                <span><@s.text name="resource.status.${resource.pendingStatus?lower_case}"/></span>
                            </#if>
                        </span>
                    </div>
                    <div class="ov-meta">
                        <span><@s.text name="basic.createdByOn"><@s.param>${(resource.creator.name)!}</@s.param><@s.param>${resource.created?date?string("MMM d, yyyy")}</@s.param></@s.text></span>
                    </div>
                </div>

                <div class="ov-acts">
                    <#if isPublished && !isDeleted>
                        <a href="${baseURL}/resource?r=${resource.shortname}" id="top-button-view-resource" class="btn btn-sm btn-outline-gbif-primary top-button">
                            <@s.text name="manage.overview.viewPage"/>
                        </a>
                    </#if>

                    <#if isDeleted>
                        <#if !disableRegistrationRights>
                            <form action='resource-undelete.do' method='post'>
                                <input name="r" type="hidden" value="${resource.shortname}" />
                                <@s.submit cssClass="btn btn-sm btn-gbif-solid top-button confirmUndeletion" name="undelete" key="button.undelete"/>
                            </form>
                        <#else>
                            <button class="btn btn-sm btn-gbif-solid ov-blocked top-button button-show-delete-resource-disabled-modal" name="undelete"><@s.text name="button.undelete"/></button>
                        </#if>
                    <#elseif canPublish>
                        <form action="publish.do?r=${resource.shortname}" method="post">
                            <textarea id="summary" name="summary" hidden></textarea>
                            <button id="publishButton" class="${publishingCheck.confirmation.cssClass} btn btn-sm btn-gbif-solid top-button" name="publish" value="Publish" type="submit">
                                <@icon name="upload" class="me-1"/>${publishLabel}
                            </button>
                        </form>
                    <#else>
                        <a href="#overview-status" id="publish-button-blocked" class="btn btn-sm btn-gbif-solid ov-blocked top-button" title="<@s.text name='manage.overview.publishBlocked'/>">
                            <@icon name="upload" class="me-1"/>${publishLabel}
                        </a>
                    </#if>

                    <#-- DOI and delete; publication links are in the Publication card. Nothing to offer once deleted -->
                    <#if !isDeleted>
                    <div class="dropdown">
                        <button class="btn btn-sm btn-outline-secondary top-button ov-more-btn" type="button" id="overview-more-actions" data-bs-toggle="dropdown" aria-expanded="false" title="<@s.text name='manage.overview.moreActions'/>" aria-label="<@s.text name='manage.overview.moreActions'/>">
                            <@icon name="more_horiz"/>
                        </button>
                        <ul class="dropdown-menu dropdown-menu-end" aria-labelledby="overview-more-actions">
                            <#if displayDoiFunctionality && !isDeleted>
                                <li>
                                    <a class="dropdown-item" id="reserve-doi" href="#">
                                        <#if resource.identifierStatus == "PUBLIC_PENDING_PUBLICATION"><@s.text name="button.delete"/> DOI<#elseif resource.identifierStatus == "PUBLIC" && resource.isAlreadyAssignedDoi()><@s.text name="button.reserve.new"/> DOI<#else><@s.text name="button.reserve"/> DOI</#if>
                                        <small><@s.text name="manage.overview.menu.doi.help"><@s.param>${organisationWithPrimaryDoiAccount.doiRegistrationAgency}</@s.param></@s.text></small>
                                    </a>
                                </li>
                            </#if>
                            <#if !isDeleted>
                                <#if displayDoiFunctionality><li><hr class="dropdown-divider"></li></#if>
                                <li>
                                    <#if !disableRegistrationRights>
                                        <#if resource.key?? && resource.status == "REGISTERED">
                                            <button class="dropdown-item text-gbif-danger button-show-delete-resource-modal" type="button" name="deleteFlag">
                                        <#else>
                                            <button class="dropdown-item text-gbif-danger proxy-button-delete-from-ipt" type="button" name="deleteFlag">
                                        </#if>
                                    <#else>
                                        <button class="dropdown-item text-gbif-danger button-show-delete-resource-disabled-modal" type="button" name="deleteFlag">
                                    </#if>
                                        <@s.text name="manage.overview.menu.delete"/>
                                        <small><#if resource.status == "REGISTERED"><@s.text name="manage.overview.menu.delete.registered"/><#else><@s.text name="manage.overview.menu.delete.help"/></#if></small>
                                    </button>
                                </li>
                            </#if>
                        </ul>
                    </div>
                    </#if>

                    <#-- the forms the delete actions submit -->
                    <div class="d-none">
                        <#if !isDeleted && !disableRegistrationRights>
                            <#if resource.key?? && resource.status == "REGISTERED">
                                <form action="resource-delete.do" method='post'>
                                    <input name="r" type="hidden" value="${resource.shortname}" />
                                    <@s.submit cssClass="confirmDeletion confirmDeletionFromIptAndGbif" name="deleteFlag" key="button.delete.fromIptAndGbif"/>
                                </form>
                            </#if>
                            <form action="resource-deleteFromIpt.do" method='post'>
                                <input name="r" type="hidden" value="${resource.shortname}" />
                                <@s.submit cssClass="confirmDeletion confirmDeletionFromIptOnly" name="deleteFlag" key="button.delete.fromIpt"/>
                            </form>
                        </#if>
                    </div>
                </div>
            </div>
        </div>
    </div>

    <#-- shown once the heading has scrolled under the navbar: the title and the same actions as the heading -->
    <nav id="resource-nav" class="resource-nav ov-bar border-bottom" aria-label="${(resource.title!resource.shortname)}" hidden>
        <div class="container">
            <div class="ov-bar-in">
                <div class="ov-bar-title">
                    <span class="fs-smaller-2 text-nowrap dt-content-link dt-content-pill type-${resourceTypeLowerCase}"><@s.text name="portal.resource.type.${resourceTypeLowerCase}"/></span>
                    <span class="ov-bar-name">${resource.title!resource.shortname}</span>
                </div>
                <div class="ov-acts">
                    <#if isPublished && !isDeleted>
                        <button type="button" class="btn btn-sm btn-outline-gbif-primary proxy-button-view-resource">
                            <@s.text name="manage.overview.viewPage"/>
                        </button>
                    </#if>
                    <#if isDeleted>
                        <#if !disableRegistrationRights>
                            <button type="button" class="btn btn-sm btn-gbif-solid proxy-button-undelete-resource"><@s.text name="button.undelete"/></button>
                        <#else>
                            <button type="button" class="btn btn-sm btn-gbif-solid ov-blocked button-show-delete-resource-disabled-modal"><@s.text name="button.undelete"/></button>
                        </#if>
                    <#else>
                        <button type="button" class="btn btn-sm btn-gbif-solid proxy-button-publish<#if !canPublish> ov-blocked</#if>"<#if !canPublish> title="<@s.text name='manage.overview.publishBlocked'/>"</#if>>
                            <@icon name="upload" class="me-1"/>${publishLabel}
                        </button>
                    </#if>
                </div>
            </div>
        </div>
    </nav>

    <div id="sections" class="container-fluid bg-body">
        <div class="container main-content-container mb-md-4 bd-layout">

            <main class="bd-main">
                <div class="bd-toc bd-toc-overview mt-4 pt-3 ps-3 mb-lg-5 text-muted">
                    <div class="fw-semibold text-gbif-header-2 mb-2 text-smaller"><@s.text name="manage.overview.onThisPage"/></div>
                    <nav id="sidebar-content" aria-label="<@s.text name='manage.overview.onThisPage'/>">
                        <ul>
                            <#if !isMetadataOnly>
                                <li><a href="#anchor-data" class="sidebar-navigation-link"><span class="ov-dot ${dataStatus}"></span><#if isDataPackage><@s.text name="manage.overview.data.title.dp"/><#else><@s.text name="manage.overview.data.title"/></#if></a></li>
                            </#if>
                            <#if !isMetadataOnly && !isDataPackage>
                                <li><a href="#anchor-phylogenies" class="sidebar-navigation-link"><span class="ov-dot ok"></span><@s.text name="manage.overview.phylogenies"/></a></li>
                            </#if>
                            <li><a href="#anchor-metadata" class="sidebar-navigation-link"><span class="ov-dot ${metadataStatus}"></span><@s.text name="manage.overview.metadata"/></a></li>
                            <li><a href="#anchor-visibility" class="sidebar-navigation-link"><span class="ov-dot ${sharingStatus}"></span><@s.text name="manage.overview.sharing.title"/></a></li>
                            <li><a href="#anchor-publish" class="sidebar-navigation-link"><span class="ov-dot ${publicationStatus}"></span><@s.text name="manage.overview.published"/></a></li>
                            <li><a href="#anchor-managers" class="sidebar-navigation-link"><span class="ov-dot ok"></span><@s.text name="manage.overview.resource.managers"/></a></li>
                        </ul>
                    </nav>

                    <div class="ov-ready">
                        <#if attention?has_content>
                            <b><@s.text name="manage.overview.attention.title"><@s.param>${attention?size}</@s.param></@s.text></b>
                            <ul>
                                <#list attention as a>
                                    <li><span class="ov-dot ${a[0]}"></span><span>${a[1]}</span></li>
                                </#list>
                            </ul>
                        <#elseif isDeleted>
                            <b><@s.text name="manage.overview.attention.readiness"/></b>
                            <ul><li><span class="ov-dot off"></span><span><@s.text name="manage.overview.banner.deleted.title"/></span></li></ul>
                        <#else>
                            <b><@s.text name="manage.overview.attention.readiness"/></b>
                            <ul><li><span class="ov-dot ok"></span><span><@s.text name="manage.overview.attention.none"/></span></li></ul>
                        </#if>
                    </div>
                </div>

                <div class="bd-content ps-lg-4 pt-4">
                    <#if !isMetadataOnly>
                        <#include "/WEB-INF/pages/manage/overview_data.ftl"/>
                    </#if>
                    <#include "/WEB-INF/pages/manage/overview_metadata.ftl"/>
                    <#include "/WEB-INF/pages/manage/overview_sharing.ftl"/>
                    <#include "/WEB-INF/pages/manage/overview_publication.ftl"/>
                </div>
            </main>
        </div>
    </div>

    <#-- dialogs (macros/dialog.ftl, styles/dialogs.css): alert dialogs ask one question, task dialogs hold a form -->
    <#assign dlgSub = resource.title!resource.shortname>

    <#assign dlgTitle><@s.text name="manage.overview.sharing.makePublic"/></#assign>
    <@dialog id="make-public-modal" title=dlgTitle sub=dlgSub>
        <div class="modal-body">
            <p><@s.text name="manage.overview.visibility.change.republish"/></p>
            <#-- a set date is published by auto-publishing (#3409): not without it -->
            <#assign publicDateAllowed = action.autoPublishingConfigurable/>
            <#assign publicDateChecked = publicDateAllowed && resource.makePublicDate?has_content/>
            <div class="form-check">
                <input class="form-check-input" type="radio" name="makePublicOptions" id="makePublicImmediately" value="makePublicImmediately" <#if !publicDateChecked>checked</#if> >
                <label class="form-check-label" for="makePublicImmediately"><@s.text name="manage.overview.visibility.change.public.immediately"/></label>
            </div>
            <div class="form-check">
                <input class="form-check-input" type="radio" name="makePublicOptions" id="makePublicAtDate" value="makePublicAtDate" <#if publicDateChecked>checked</#if><#if !publicDateAllowed> disabled</#if> >
                <label class="form-check-label" for="makePublicAtDate"><@s.text name="manage.overview.visibility.change.public.date"/></label>
            </div>
            <#if !publicDateAllowed>
                <div class="ov-banner info compact mt-2" role="status">
                    <@icon name="lock" class="ov-ic"/>
                    <div class="ov-grow"><@s.text name=cfg.autoPublishingEnabled?then("manage.overview.visibility.change.public.date.adminOnly", "manage.overview.visibility.change.public.date.off")/></div>
                </div>
            </#if>
            <div id="makePublicDateTimeWrapper" class="pt-2 ps-4" style="display: none !important;">
                <form id="make-public-modal-form" action="resource-makePublic.do" method="post">
                    <input name="r" type="hidden" value="${resource.shortname}"/>
                    <#if resource.makePublicDate?has_content>
                        <input id="makePublicDateTime" name="makePublicDateTime" class="form-control form-control-sm w-auto" type="datetime-local" aria-label="<@s.text name='manage.overview.visibility.change.public.date'/>" value="${resource.makePublicDate?datetime?string["yyyy-MM-dd'T'HH:mm"]}" />
                    <#else>
                        <input id="makePublicDateTime" name="makePublicDateTime" class="form-control form-control-sm w-auto" type="datetime-local" aria-label="<@s.text name='manage.overview.visibility.change.public.date'/>" value="${makePublicDateTime!}" />
                    </#if>
                    <div class="form-text"><@s.text name="manage.overview.visibility.change.public.date.help"/></div>
                </form>
            </div>
            <form id="cancel-make-public" action="resource-cancelVisibilityChange.do" method="post">
                <input name="r" type="hidden" value="${resource.shortname}"/>
            </form>
        </div>
        <div class="modal-footer">
            <#if resource.makePublicDate?has_content>
                <button id="cancelMakePublic" type="submit" form="cancel-make-public" class="btn btn-sm btn-outline-secondary me-auto"><@s.text name="button.reset"/></button>
            </#if>
            <@dialogCancel/>
            <button type="submit" form="make-public-modal-form" class="btn btn-sm btn-gbif-solid"><@s.text name="manage.overview.sharing.makePublic"/></button>
        </div>
    </@dialog>

    <#assign dlgTitle><@s.text name="manage.overview.confirm.private.title"><@s.param>${resource.shortname}</@s.param></@s.text></#assign>
    <@dialog id="make-private-modal" title=dlgTitle tone="warn" alert=true>
        <div class="modal-body">
            <p><@s.text name="manage.overview.visibility.change.republish"/></p>
            <form id="make-private-modal-form" action="resource-makePrivate.do" method="post">
                <input name="r" type="hidden" value="${resource.shortname}"/>
                <input name="unpublish" type="hidden" value="Change"/>
            </form>
        </div>
        <div class="modal-footer">
            <@dialogCancel/>
            <button type="submit" form="make-private-modal-form" class="btn btn-sm btn-gbif-solid"><@s.text name="manage.overview.sharing.makePrivate"/></button>
        </div>
    </@dialog>

    <#assign dlgTitle><@s.text name="manage.overview.confirm.cancelChange.title"><@s.param>${(resource.pendingStatus!)?lower_case}</@s.param></@s.text></#assign>
    <@dialog id="cancel-visibility-change-modal" title=dlgTitle tone="warn" alert=true>
        <div class="modal-body">
            <p><@s.text name="manage.overview.confirm.cancelChange.text"><@s.param>${(resource.status!)?lower_case}</@s.param></@s.text></p>
            <form id="cancel-visibility-change-modal-form" action="resource-cancelVisibilityChange.do" method="post">
                <input name="r" type="hidden" value="${resource.shortname}"/>
            </form>
        </div>
        <div class="modal-footer">
            <@dialogCancel key="button.close"/>
            <button type="submit" form="cancel-visibility-change-modal-form" class="btn btn-sm btn-gbif-solid"><@s.text name="manage.overview.sharing.cancelChange"/></button>
        </div>
    </@dialog>

    <#assign dlgTitle><@s.text name="manage.overview.cantChangeVisibility"/></#assign>
    <@dialog id="visibility-disabled-modal" title=dlgTitle tone="warn" alert=true>
        <div class="modal-body">
            <#if resource.status == "DELETED">
                <@s.text name="manage.overview.visibility.warning.deleted"/>
            <#elseif resource.status == "REGISTERED">
                <@s.text name="manage.overview.visibility.warning.registered"/>
            <#elseif resource.identifierStatus?has_content && (resource.identifierStatus == "PUBLIC" || resource.identifierStatus == "UNAVAILABLE")>
                <@s.text name="manage.overview.visibility.warning.identifier"/>
            <#else>
                <@s.text name="manage.overview.visibility.warning.general"/>
            </#if>
        </div>
        <div class="modal-footer">
            <@dialogCancel key="button.close"/>
        </div>
    </@dialog>

    <#assign dlgTitle><@s.text name="manage.overview.data.addSource"/></#assign>
    <@dialog id="source-data-modal" title=dlgTitle sub=dlgSub>
        <div class="modal-body">
            <form id="addSourceForm" action='addsource.do' method='post' enctype="multipart/form-data">
                <input name="r" type="hidden" value="${resource.shortname}"/>
                <input name="validate" type="hidden" value="false"/>

                <#-- File / URL / SQL as a segmented control; the script below switches the form under it -->
                <div class="dlg-seg" role="tablist" aria-label="<@s.text name='manage.overview.data.addSource'/>">
                    <button id="tab-source-file" class="source-type-opt tab-selected" type="button" role="tab" aria-selected="true">
                        <@icon name="upload"/><@s.text name="manage.source.file"/>
                    </button>
                    <button id="tab-source-url" class="source-type-opt" type="button" role="tab" aria-selected="false">
                        <@icon name="link"/>URL
                    </button>
                    <button id="tab-source-sql" class="source-type-opt" type="button" role="tab" aria-selected="false">
                        <@icon name="dns_outlined"/>SQL
                    </button>
                </div>

                <#-- click to choose files, or drop them here -->
                <button type="button" id="chooseFilesButton" class="dlg-drop mt-3">
                    <span class="dlg-drop-in">
                        <span class="dlg-drop-icon"><@icon name="cloud_upload"/></span>
                        <span class="dlg-drop-main"><b><@s.text name="button.chooseFiles"/></b> <@s.text name="dialog.drop.or"/></span>
                        <span id="callout-file-upload-info" class="dlg-drop-help"><@s.text name="manage.source.file.multipleUpload"/></span>
                    </span>
                </button>

                <div id="callout-source-exists" class="callout callout-warning text-smaller mt-3" style="display: none;">
                    <@s.text name="manage.resource.addSource.sameName.confirm"/>
                    <a id="btn-confirm-source-overwrite" class="confirmOverwriteSourceLink custom-link" href="#">
                        <@s.text name="button.confirm"/>
                    </a>
                </div>

                <div id="callout-not-enough-space" class="callout callout-danger text-smaller" style="display: none;">
                    <@s.text name="manage.resource.addSource.notEnoughSpace"><@s.param>${freeDiscSpaceReadable}</@s.param></@s.text>
                </div>

                <input id="fileInput" type="file" multiple style="display: none;" />
                <div id="fileList"></div>
                <#-- shown when the dialog is closed while the server processes the uploaded files, which can't be stopped (#3264) -->
                <div aria-live="polite">
                    <p id="upload-processing-note" class="fs-smaller text-discreet mt-2 mb-0" hidden><@s.text name="manage.overview.source.upload.processing"/></p>
                </div>

                <ul id="field-error-file" class="invalid-feedback list-unstyled field-error my-1">
                    <li class="text-start">
                        <span><@s.text name="manage.overview.source.file.too.big"/></span>
                    </li>
                </ul>

                <div>
                    <input type="text" id="sourceName" name="sourceName" class="form-control form-control-sm my-1" placeholder="<@s.text name='source.name'/>" aria-label="<@s.text name='source.name'/>" style="display: none">
                    <ul id="field-error-sourceName" class="invalid-feedback list-unstyled field-error my-1">
                        <li class="text-start">
                            <span><@s.text name="manage.source.name.empty"/></span>
                        </li>
                    </ul>
                </div>

                <div>
                    <input type="url" id="url" name="url" class="form-control form-control-sm my-1" placeholder="URL" aria-label="URL" style="display: none">
                    <ul id="field-error-url" class="invalid-feedback list-unstyled field-error my-1">
                        <li class="text-start">
                            <@s.text name="validation.required"><@s.param><@s.text name="manage.source.url"/></@s.param></@s.text>
                        </li>
                    </ul>
                </div>

                <div id="url-source-info-block" style="display: none;">
                    <div id="url-source-info-block-inner" class="d-flex justify-content-start fs-smaller-2">
                        <div id="url-source-check-link-wrapper" class="me-3" style="display: none;">
                            <a id="check-url-source-link" class="smaller-action-link-button action-link-button-primary" href="#"><@s.text name="manage.source.url.checkUrl"/></a>
                        </div>
                        <div id="url-source-check-status-wrapper" class="me-3" style="display: none;">
                            <@icon name="cancel" class="text-gbif-danger" id="url-source-check-status-fail" style="display: none;"/>
                            <@icon name="check_circle" class="text-gbif-success" id="url-source-check-status-success" style="display: none;"/>
                        </div>
                        <div id="url-source-size-wrapper" class="me-3" style="display: none;">
                            <strong><@s.text name="manage.source.url.checkUrl.size"/>:</strong> <span id="url-source-size">?</span>
                        </div>
                        <div id="url-source-content-type-wrapper" style="display: none;">
                            <strong><@s.text name="manage.source.url.checkUrl.type"/>:</strong> <span id="url-source-content-type">?</span>
                        </div>
                        <div id="url-source-error-message-wrapper" class="text-gbif-danger" style="display: none;">
                            <@s.text name="manage.source.url.checkUrl.failed"/>
                        </div>
                    </div>
                </div>

                <#-- URL of a zip archive: a source for each of its data files, not only one (#3035) -->
                <div id="url-source-each-archive-file-wrapper" class="form-check text-start mt-2" style="display: none;">
                    <input id="eachArchiveFile" name="eachArchiveFile" type="checkbox" value="true" class="form-check-input">
                    <label for="eachArchiveFile" class="form-check-label fs-smaller"><@s.text name="manage.source.url.eachArchiveFile"/></label>
                    <div class="fs-smaller text-discreet"><@s.text name="manage.source.url.eachArchiveFile.help"/></div>
                </div>

                <input id="sourceType" type="hidden" name="sourceType" value="source-sql"/>
            </form>
        </div>
        <div class="modal-footer">
            <input type="submit" form="addSourceForm" value="<@s.text name='button.clear'/>" id="clear" name="clear" class="btn btn-sm btn-outline-secondary me-auto" style="display: none;">
            <@dialogCancel/>
            <a id="sendButton" href="#" class="btn btn-sm btn-gbif-solid" style="display: none;"><@s.text name="button.upload"/></a>
            <input type="submit" form="addSourceForm" value="<@s.text name='button.add'/>" id="add" name="add" class="btn btn-sm btn-gbif-solid" style="display: none;">
            <#-- replaces the buttons above when the dialog is closed during an upload (#3264) -->
            <div id="upload-stop-prompt" class="w-100 align-items-center gap-2" style="display: none;">
                <#-- read out with the focused "Keep uploading" button -->
                <span id="upload-stop-question" class="me-auto fs-smaller">
                    <strong><@s.text name="manage.overview.source.upload.stop.question"/></strong>
                    <@s.text name="manage.overview.source.upload.stop.text"/>
                    <span id="upload-stop-processing" hidden><@s.text name="manage.overview.source.upload.stop.processing"/></span>
                </span>
                <button type="button" id="upload-keep" class="btn btn-sm btn-outline-secondary text-nowrap" aria-describedby="upload-stop-question"><@s.text name="manage.overview.source.upload.keep"/></button>
                <button type="button" id="upload-stop" class="btn btn-sm btn-danger text-nowrap"><@s.text name="manage.overview.source.upload.stop"/></button>
            </div>
        </div>
    </@dialog>

    <#assign numberOfPotentialCores=potentialCores?size />
    <#-- a mapping is added together with its source: only sources that can be read, the only one chosen already -->
    <#assign mappableSources = resource.sources?filter(x -> x.readable)/>
    <#assign dlgTitle><@s.text name="manage.overview.data.addMapping"/></#assign>
    <@dialog id="mapping-modal" title=dlgTitle sub=dlgSub>
        <div class="modal-body">
            <#if (numberOfPotentialCores>0) && mappableSources?has_content>
                <form id="addMappingForm" action='mapping.do' method='post'>
                    <input name="r" type="hidden" value="${resource.shortname}"/>
                    <label class="form-label text-smaller mb-1" for="add-mapping-source"><@s.text name="manage.mapping.source"/></label>
                    <div class="mb-3">
                        <select name="source" class="form-select form-select-sm" id="add-mapping-source" required data-default="<#if mappableSources?size == 1>${mappableSources[0].name}</#if>">
                            <#if (mappableSources?size > 1)><option value=""></option></#if>
                            <#list mappableSources as src>
                                <option value="${src.name}">${src.name}</option>
                            </#list>
                        </select>
                    </div>
                    <label class="form-label text-smaller mb-1" for="rowType"><@s.text name="manage.overview.data.mapTo"/></label>
                    <select name="id" class="form-select form-select-sm" id="rowType" size="1">
                        <optgroup label="<@s.text name='manage.overview.DwC.Mappings.cores.select'/>">
                            <#list potentialCores as c>
                                <#if c?has_content>
                                    <option value="${c.rowType}" data-description="${c.description!}">${c.title}</option>
                                </#if>
                            </#list>
                        </optgroup>
                        <#if (potentialExtensions?size>0)>
                            <optgroup label="<@s.text name='manage.overview.DwC.Mappings.extensions.select'/>">
                                <#list potentialExtensions as e>
                                    <#if e?has_content>
                                        <option value="${e.rowType}" data-description="${e.description!}">${e.title}</option>
                                    </#if>
                                </#list>
                            </optgroup>
                        </#if>
                    </select>
                    <#-- what the chosen core type or extension is for, and all its terms in a new tab (manage/extension.do) -->
                    <div class="am-ext" id="add-mapping-ext">
                        <p class="am-ext-desc" id="add-mapping-ext-desc"></p>
                        <a id="add-mapping-ext-link" href="extension.do" target="_blank" rel="noopener"><@s.text name="manage.mapping.termsAndDefinitions"/></a>
                    </div>
                </form>
            <#elseif isDataPackage>
                <@s.text name="manage.overview.mappings.cantdo"/>
            <#else>
                <@s.text name="manage.overview.DwC.Mappings.cantdo"/>
            </#if>
        </div>
        <div class="modal-footer">
            <@dialogCancel/>
            <#if (numberOfPotentialCores>0) && mappableSources?has_content>
                <button type="submit" id="add-mapping-submit" name="add" value="Add" form="addMappingForm" class="btn btn-sm btn-gbif-solid"><@s.text name="button.add"/></button>
            </#if>
        </div>
    </@dialog>

    <#if !isMetadataOnly && !isDataPackage>
        <#assign dlgTitle><@s.text name="manage.overview.phylogenies"/></#assign>
        <@dialog id="phylogeny-modal" title=dlgTitle>
            <div class="modal-body">
                <form id="upload-phylogeny-form" action="phylogeny-upload.do" method="post" enctype="multipart/form-data">
                    <input name="r" type="hidden" value="${resource.shortname}"/>
                    <input id="phylogeny-file-input" type="file" name="phylogenyFile" class="form-control form-control-sm my-1" accept=".nwk,.newick,.nhx,.tre,.tree,.trees,.treefile,.nex,.nexus,.nxs,.xml,.phyloxml" required/>
                    <div id="phylogeny-file-error" class="text-smaller text-gbif-danger mt-1" hidden></div>
                    <div class="text-smaller text-muted mt-2"><@s.text name="manage.overview.phylogenies.upload.help"/></div>
                </form>
            </div>
            <div class="modal-footer">
                <@dialogCancel/>
                <button id="phylogeny-upload-button" type="submit" form="upload-phylogeny-form" class="btn btn-sm btn-gbif-solid"><@s.text name="button.upload"/></button>
            </div>
        </@dialog>
    </#if>

    <#assign dlgTitle><#if isEmlBased><@s.text name="manage.overview.metadata.uploadEml"/><#else><@s.text name="manage.overview.metadata.upload"/></#if></#assign>
    <@dialog id="metadata-modal" title=dlgTitle sub=dlgSub>
        <div class="modal-body">
            <#if isDataPackage && !isDwcDp>
                <form id="upload-metadata-form" action='replace-datapackage-metadata.do' method='post' enctype="multipart/form-data">
                    <input name="r" type="hidden" value="${resource.shortname}"/>
                    <#if resource.citationAutoGenerated>
                        <div id="callout-metadata-citation-override-info" class="callout callout-warning text-smaller mt-0 mb-2">
                            <@s.text name="manage.overview.metadata.citation.overridden"/>
                        </div>
                    </#if>
                    <@s.file name="datapackageMetadataFile" cssClass="form-control form-control-sm my-1"/>
                    <div id="datapackage-metadata-validate" class="text-smaller" style="display: none;">
                        <@checkbox name="validateDatapackageMetadata" i18nkey="button.validate" />
                    </div>
                </form>
            <#else>
                <form id="upload-metadata-form" action='replace-eml.do' method='post' enctype="multipart/form-data">
                    <input name="r" type="hidden" value="${resource.shortname}"/>
                    <@s.file name="emlFile" cssClass="form-control form-control-sm my-1"/>
                    <div id="eml-validate" style="display: none;">
                        <@checkbox name="validateEml" i18nkey="button.validate" />
                    </div>
                </form>
            </#if>
        </div>
        <div class="modal-footer">
            <#if isDataPackage && !isDwcDp>
                <button id="datapackageMetadataCancel" type="button" class="btn btn-sm btn-outline-secondary" data-bs-dismiss="modal"><@s.text name="button.cancel"/></button>
                <button type="submit" form="upload-metadata-form" value="Replace" id="datapackageMetadataReplace" name="datapackageMetadataReplace" class="btn btn-sm btn-gbif-solid" style="display:none;"><@s.text name="button.replace"/></button>
            <#else>
                <button id="emlCancel" type="button" class="btn btn-sm btn-outline-secondary" data-bs-dismiss="modal"><@s.text name="button.cancel"/></button>
                <button type="submit" form="upload-metadata-form" value="Replace" id="emlReplace" name="emlReplace" class="btn btn-sm btn-gbif-solid" style="display:none;"><@s.text name="button.replace"/></button>
            </#if>
        </div>
    </@dialog>

    <#assign dlgTitle><@s.text name="manage.overview.networks.title"/></#assign>
    <@dialog id="networks-modal" title=dlgTitle sub=dlgSub>
        <div class="modal-body">
            <#if resource.status == "DELETED">
                <@s.text name="manage.overview.networks.deleted"/>
            <#elseif resource.key?has_content>
                <#-- filled from /manager-api/networks when the dialog opens -->
                <p id="networks-loading" class="text-muted mb-0"><@s.text name="manage.overview.networks.loading"/></p>
                <p id="networks-unavailable" class="mb-0" style="display: none;"><@s.text name="manage.overview.networks.registryAccess"/></p>
                <p id="networks-empty" class="mb-0" style="display: none;"><@s.text name="manage.overview.networks.select.empty"/></p>
                <div id="networks-select" style="display: none;">
                    <div id="obis-network-validation-notification" class="callout callout-info text-smaller mt-0" style="display: none;">
                        <@s.text name="manage.overview.networks.obis.notification"/>
                    </div>
                    <form id="addNetworkForm" action='resource-addNetwork.do' method='post'>
                        <input name="r" type="hidden" value="${resource.shortname}"/>
                        <select name="id" class="form-select form-select-sm" id="network" size="1" aria-label="<@s.text name='manage.overview.networks.select'/>">
                            <option value="" disabled selected><@s.text name='manage.overview.networks.select'/></option>
                        </select>
                    </form>
                </div>
            <#else>
                <@s.text name="manage.overview.networks.not.registered"/>
            </#if>
        </div>
        <div class="modal-footer">
            <@dialogCancel/>
            <button type="submit" form="addNetworkForm" value="Add" id="add-network" name="add" class="btn btn-sm btn-gbif-solid" style="display: none;"><@s.text name="button.add"/></button>
        </div>
    </@dialog>

    <#if resource.isDwcDp() && resource.status=="REGISTERED" && currentUser.hasRegistrationRights()>
        <#assign dlgTitle><@s.text name="manage.overview.registration.datasetType.change"/></#assign>
        <@dialog id="dwc-dp-dataset-type-modal" title=dlgTitle sub=dlgSub>
            <div class="modal-body">
                <p class="mb-2"><@s.text name="manage.overview.registration.datasetType.change.confirm"/></p>
                <form id="dwcDpDatasetTypeForm" action="resource-updateDwcDpDatasetType.do" method="post">
                    <input name="r" type="hidden" value="${resource.shortname}"/>
                    <select name="dwcDpDatasetType" class="form-select form-select-sm" id="registeredDwcDpDatasetType" size="1" aria-label="<@s.text name='manage.overview.registration.datasetType'/>">
                        <option value="" disabled <#if !resource.dwcDpDatasetType??>selected</#if>><@s.text name="manage.overview.registration.datasetType.select"/></option>
                        <#list action.getDwcDpRegistrationDatasetTypes() as datasetType>
                            <option value="${datasetType.name()}" <#if resource.dwcDpDatasetType?? && resource.dwcDpDatasetType == datasetType>selected</#if>><@s.text name="portal.resource.type.${datasetType.name()?lower_case?replace('_', '')}"/></option>
                        </#list>
                    </select>
                </form>
            </div>
            <div class="modal-footer">
                <@dialogCancel/>
                <button type="submit" form="dwcDpDatasetTypeForm" id="update-dwc-dp-dataset-type" class="btn btn-sm btn-gbif-solid" <#if !resource.dwcDpDatasetType??>style="display: none;"</#if>><@s.text name="button.update"/></button>
            </div>
        </@dialog>
    </#if>

    <#assign numberOfPotentialManagers=potentialManagers?size />
    <#assign dlgTitle><@s.text name="manage.overview.resource.managers"/></#assign>
    <@dialog id="managers-modal" title=dlgTitle sub=dlgSub>
        <div class="modal-body">
            <#if (numberOfPotentialManagers>0)>
                <form id="addManagerForm" action='resource-addManager.do' method='post'>
                    <input name="r" type="hidden" value="${resource.shortname}"/>
                    <select name="id" class="form-select form-select-sm" id="manager" size="1" aria-label="<@s.text name='manage.overview.resource.managers.select'/>">
                        <option value="" disabled selected><@s.text name='manage.overview.resource.managers.select'/></option>
                        <#list potentialManagers?sort_by("name") as u>
                            <option value="${u.email}">${u.name}</option>
                        </#list>
                    </select>
                </form>
            <#else>
                <@s.text name="manage.overview.resource.managers.select.empty"/>
            </#if>
        </div>
        <div class="modal-footer">
            <@dialogCancel/>
            <#if (numberOfPotentialManagers>0)>
                <button type="submit" form="addManagerForm" value="Add" id="add-manager" name="add" class="btn btn-sm btn-gbif-solid" style="display: none;"><@s.text name="button.add"/></button>
            </#if>
        </div>
    </@dialog>

    <#-- the DOI dialog explains and asks at once: its button reserves or deletes the DOI, no second confirmation -->
    <#assign doiActionable = organisationWithPrimaryDoiAccount?? && currentUser.hasRegistrationRights()>
    <#assign dlgTitle><#if !doiActionable>DOI<#elseif resource.identifierStatus == "PUBLIC_PENDING_PUBLICATION"><@s.text name="manage.overview.confirm.doi.delete.title"/><#elseif resource.identifierStatus == "PUBLIC" && resource.isAlreadyAssignedDoi()><@s.text name="manage.overview.confirm.doi.reserveNew.title"><@s.param>${resource.shortname}</@s.param></@s.text><#else><@s.text name="manage.overview.confirm.doi.reserve.title"><@s.param>${resource.shortname}</@s.param></@s.text></#if></#assign>
    <@dialog id="reserve-doi-modal" title=dlgTitle tone=doiActionable?then((resource.identifierStatus == "PUBLIC_PENDING_PUBLICATION")?then("danger", "info"), "warn") alert=true>
        <div class="modal-body">
            <#if !organisationWithPrimaryDoiAccount??>
                <@s.text name="manage.overview.publishing.doi.reserve.prevented.noOrganisation" escapeHtml=true/>
            <#elseif !currentUser.hasRegistrationRights()>
                <@s.text name="manage.resource.status.doi.forbidden"/>&nbsp;<@s.text name="manage.resource.role.change"/>
            <#elseif resource.identifierStatus == "UNRESERVED">
                <@s.text name="manage.overview.publishing.doi.reserve.help" escapeHtml=true/>
            <#elseif resource.identifierStatus == "PUBLIC_PENDING_PUBLICATION">
                <@s.text name="manage.overview.publishing.doi.delete.help" escapeHtml=true/>
            <#elseif resource.identifierStatus == "PUBLIC" && resource.isAlreadyAssignedDoi() >
                <@s.text name="manage.overview.publishing.doi.reserve.new.help" escapeHtml=true/>
            </#if>
        </div>
        <div class="modal-footer">
            <#if doiActionable>
                <@dialogCancel/>
                <@nextDoiButtonTD/>
            <#else>
                <@dialogCancel key="button.close"/>
            </#if>
        </div>
    </@dialog>

    <#-- registered resources: one dialog chooses where to delete; deleting from GBIF.org asks for the shortname -->
    <#assign dlgTitle><@s.text name="manage.overview.confirm.delete.title"><@s.param>${resource.shortname}</@s.param></@s.text></#assign>
    <@dialog id="delete-resource-modal" title=dlgTitle tone="danger" alert=true>
        <div class="modal-body">
            <#if resource.isAlreadyAssignedDoi()><p><@s.text name="manage.resource.delete.confirm.doi"/></p></#if>
            <p><@s.text name="manage.overview.confirm.delete.registered"/></p>
            <div class="form-check mb-2">
                <input class="form-check-input" type="radio" name="deleteWhere" id="delete-where-ipt" value="ipt">
                <label class="form-check-label" for="delete-where-ipt">
                    <b><@s.text name="manage.overview.confirm.delete.fromIpt"/></b><br>
                    <span class="text-muted"><@s.text name="manage.overview.confirm.delete.fromIpt.help"/></span>
                </label>
            </div>
            <div class="form-check">
                <input class="form-check-input" type="radio" name="deleteWhere" id="delete-where-gbif" value="gbif">
                <label class="form-check-label" for="delete-where-gbif">
                    <b><@s.text name="manage.overview.confirm.delete.fromGbif"/></b><br>
                    <span class="text-muted"><@s.text name="manage.overview.confirm.delete.fromGbif.help"/></span>
                </label>
            </div>
            <div class="dlg-extra dlg-type" id="delete-type-wrap" hidden>
                <label class="form-label" for="delete-type"></label>
                <input type="text" class="form-control form-control-sm" id="delete-type" autocomplete="off" spellcheck="false">
            </div>
        </div>
        <div class="modal-footer">
            <span class="dlg-hint" id="delete-resource-hint"><@s.text name="manage.overview.confirm.delete.choose"/></span>
            <@dialogCancel/>
            <button type="button" class="btn btn-sm btn-danger" id="delete-resource-confirm" aria-describedby="delete-resource-hint" disabled><@s.text name="button.delete"/></button>
        </div>
    </@dialog>

    <#assign dlgTitle><#if resource.status == "DELETED"><@s.text name="manage.overview.cantUndelete"/><#else><@s.text name="manage.overview.cantDelete"/></#if></#assign>
    <@dialog id="delete-resource-disabled-modal" title=dlgTitle tone="warn" alert=true>
        <div class="modal-body">
            <#if !currentUser.hasRegistrationRights()>
                <#if resource.status == "DELETED">
                    <@s.text name="manage.resource.status.undeletion.forbidden"/>&nbsp;<@s.text name="manage.resource.role.change"/>
                <#elseif resource.isAlreadyAssignedDoi()?string == "true" || resource.status == "REGISTERED">
                    <@s.text name="manage.resource.status.deletion.forbidden"/>&nbsp;<@s.text name="manage.resource.role.change"/>
                </#if>
            </#if>
        </div>
        <div class="modal-footer">
            <@dialogCancel key="button.close"/>
        </div>
    </@dialog>

    <#-- mapping preview (mappingPeek.do, peek.ftl); the title is the mapping's name -->
    <@dialog id="peek-modal" title="" sub=dlgSub size="wide">
        <div class="modal-body">
            <div id="peek-modal-content" class="p-3"></div>
        </div>
        <div class="modal-footer">
            <@dialogCancel key="button.close"/>
        </div>
    </@dialog>

    <#assign dlgTitle><@s.text name="manage.overview.metadata"/></#assign>
    <@dialog id="datapackage-metadata-modal" title=dlgTitle sub=dlgSub size="wide">
        <div class="modal-body">
            <pre id="json-raw-data" class="fs-smaller-2 m-0 p-3">${datapackageMetadataRaw!}</pre>
        </div>
        <div class="modal-footer">
            <@dialogCancel key="button.close"/>
        </div>
    </@dialog>

    <#if !isDataPackage || isDwcDp || isColDp>
        <#if isColDp>
            <#assign isMetadataValid=!colMetadataErrors?has_content />
        <#else>
            <#assign isMetadataValid=!errorCollector.hasErrors() />
        </#if>
        <#assign dlgTitle><@s.text name="manage.overview.metadata.modal.result"/>: <#if isMetadataValid><@s.text name="manage.overview.metadata.modal.valid"/><#else><@s.text name="manage.overview.metadata.modal.invalid"/></#if></#assign>

        <#assign metadataSections = {
        "BASIC_SECTION": "basic",
        "CONTACTS_SECTION": "contacts",
        "COVERAGE_SECTION": "coverage",
        "PROJECT_SECTION": "project",
        "METHODS_SECTION": "methods",
        "CITATIONS_SECTION": "citations",
        "COLLECTIONS_SECTION": "collections"
        }/>

        <#-- invalid metadata blocks publishing: a red circle, as in the "Not ready to publish" banner (triangles are for
             warnings that don't block) -->
        <@dialog id="metadata-validation-result-modal" title=dlgTitle tone=isMetadataValid?then("ok", "danger") iconName=isMetadataValid?then("", "error") sub=dlgSub>
            <#if !isMetadataValid>
            <#-- a card per metadata section: its own problems, then each item's (MetadataReport). Names and messages can
                 hold what users typed: the template's HTML auto-escaping covers them -->
            <div class="modal-body">
                <#if isColDp>
                    <#-- ColDP metadata comes with the data and isn't edited in the IPT: no section, no Edit -->
                    <div class="ov-vr">
                        <div class="ov-vr-body">
                            <ul class="ov-vr-list">
                                <#list colMetadataErrors as error>
                                    <li><span class="ov-dot bad" aria-hidden="true"></span><span>${error?no_esc}</span></li>
                                </#list>
                            </ul>
                        </div>
                    </div>
                <#else>
                    <#list action.metadataReport as vr>
                        <#assign sectionSlug = metadataSections[vr.section]!vr.section>
                        <section class="ov-vr" aria-labelledby="vr-${sectionSlug}">
                            <div class="ov-vr-head">
                                <h3 id="vr-${sectionSlug}"><@s.text name="submenu.${sectionSlug}"/></h3>
                                <a class="ov-dlg-act" href="${baseURL}/manage/metadata-${sectionSlug}.do?r=${resource.shortname}">
                                    <@icon name="edit"/> <@s.text name="button.edit"/>
                                </a>
                            </div>
                            <div class="ov-vr-body">
                                <#if vr.problems?has_content><@vrProblems vr.problems/></#if>
                                <#list vr.items as item>
                                    <div class="ov-vr-item">
                                        <h4><#if item.name??>${item.name}<#else><@s.text name=item.key><@s.param>${item.number?c}</@s.param></@s.text></#if></h4>
                                        <@vrProblems item.problems/>
                                    </div>
                                </#list>
                            </div>
                        </section>
                    </#list>
                </#if>
            </div>
            </#if>
            <div class="modal-footer">
                <@dialogCancel key="button.close"/>
            </div>
        </@dialog>
    </#if>

<#-- the problems in the metadata validation report, with how many things each is about when more than one -->
<#macro vrProblems problems>
    <ul class="ov-vr-list">
        <#list problems as p><li><span class="ov-dot bad" aria-hidden="true"></span><span>${p.message}<#if (p.count > 1)> <span class="ov-vr-count">(${p.count?c})</span></#if></span></li></#list>
    </ul>
</#macro>

<#include "/WEB-INF/pages/inc/footer.ftl">
