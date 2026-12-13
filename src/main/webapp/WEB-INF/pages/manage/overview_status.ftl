<#-- @ftlvariable name="" type="org.gbif.ipt.action.manage.OverviewAction" -->
<#--
  What the resource overview shows up front, worked out once and used by the banner, the sidebar and the sections:
  - publishBlockers: why the next version can't be published, from PublishingCheck
  - attention: everything that needs a look, worst first
  - section statuses: the dots in "On this page"
-->
<#assign isMetadataOnly = resource.coreType?has_content && resource.coreType == metadataType>
<#assign isDwcDp = resource.isDwcDp()>
<#assign isColDp = resource.coreType?has_content && resource.coreType == "coldp">
<#assign isEmlBased = !isDataPackage || isDwcDp>
<#assign isDeleted = resource.status == "DELETED">
<#-- the metadata validation report dialog exists only for these -->
<#assign hasValidationReport = !isDataPackage || isDwcDp || isColDp>
<#assign isPublished = resource.lastPublished??>
<#assign lastPublishedMs = isPublished?then(resource.lastPublished?long, 0)>
<#assign currentVersion = isDataPackage?then((resource.metadataVersion)!"", (resource.emlVersion.toPlainString())!"")>
<#assign nextVersion = resource.nextVersionPlainString>
<#assign autoPublicationSuspendedForThisResource = action.hasMaxProcessFailures()>
<#assign autoPublicationEnabledForIPT = cfg.autoPublishingEnabled/>
<#assign usesAutoPublishing = resource.usesAutoPublishing() && autoPublicationEnabledForIPT>
<#-- a make public date is one auto-publication on that date (#3409); it waits while auto-publishing is off for the IPT -->
<#assign publicDateSet = resource.hasPublicDate()>
<#assign publicDateRuns = publicDateSet && autoPublicationEnabledForIPT>
<#-- the next unattended publication: the schedule's or the make public date's, whichever comes first -->
<#assign scheduledNext = "">
<#if usesAutoPublishing && !autoPublicationSuspendedForThisResource && resource.nextPublished??>
    <#assign scheduledNext = resource.nextPublished>
</#if>
<#if publicDateRuns && (!scheduledNext?has_content || resource.makePublicDate?long < scheduledNext?long)>
    <#assign scheduledNext = resource.makePublicDate>
</#if>
<#assign displayDoiFunctionality = (organisationWithPrimaryDoiAccount.key)?has_content && (resource.organisation.key)?has_content
    && (organisationWithPrimaryDoiAccount.key == resource.organisation.key || currentUser.role == "Admin" || resourceOrganisationAssociatedWithDoiAgency)
    && currentUser.hasRegistrationRights()>
<#assign isStatusPending = resource.pendingStatus?has_content && resource.status != resource.pendingStatus>
<#assign nextVisibility = isStatusPending?then(resource.pendingStatus, resource.status)>

<#-- sources and how they're used -->
<#function isSourceChanged src>
    <#return isPublished && (src.lastModified)?? && (src.lastModified?long > lastPublishedMs)>
</#function>
<#function isMappingChanged m>
    <#return isPublished && (m.lastModified)?? && (m.lastModified?long > lastPublishedMs)>
</#function>
<#-- a data package mapping needs review when it was made against another schema version, or its table or fields are gone -->
<#function dataPackageMappingHasIssues m>
    <#return ((m.version!"") != ((m.dataPackageSchema.version)!"")) || m.tableSchemaMissing || m.unresolvedFieldNames?has_content>
</#function>

<#assign mappedSourceNames = []>
<#if isDataPackage>
    <#list resource.dataPackageMappings! as m>
        <#if (m.source.name)??><#assign mappedSourceNames = mappedSourceNames + [m.source.name]></#if>
    </#list>
<#else>
    <#list resource.mappings! as m>
        <#if (m.source.name)??><#assign mappedSourceNames = mappedSourceNames + [m.source.name]></#if>
    </#list>
</#if>
<#assign unmappedSources = resource.sources?filter(src -> !mappedSourceNames?seq_contains(src.name))>
<#assign unreadableSources = resource.sources?filter(src -> !src.readable)>
<#assign changedSources = resource.sources?filter(src -> isSourceChanged(src))>
<#-- mapped URL and SQL sources are read again at each publication: changes in their data can't be seen from dates -->
<#assign liveSources = resource.sources?filter(src -> (src.isUrlSource() || src.isSqlSource()) && mappedSourceNames?seq_contains(src.name))>
<#assign liveSourceNames = liveSources?map(src -> src.name)>
<#-- names a few, counts many -->
<#assign liveSourcesNote><#if (liveSources?size > 3)><@s.text name="manage.overview.data.liveSourcesCount"/><#elseif liveSources?has_content><@s.text name="manage.overview.data.liveSources"><@s.param><#list liveSources as src>"${src.name}"<#sep>, </#sep></#list></@s.param></@s.text></#if></#assign>

<#-- Darwin Core mappings as rows: core first, then extensions. "mid" is the mapping's index within its row type, as mapping.do expects -->
<#assign classRows = []>
<#if !isDataPackage>
    <#list resource.getMappedExtensions() as ext>
        <#list resource.getMappings(ext.rowType) as m>
            <#-- undefined: mapped terms the installed extension doesn't define, left out when publishing (#3382); worked out
                 once per mapping, as every field is looked up in the extension -->
            <#assign classRows = classRows + [{"m": m, "mid": m_index, "ext": ext, "core": ext.rowType == (resource.coreRowType)!"",
                "undefined": m.undefinedTermNames, "undefinedCount": m.undefinedFields?size}]>
        </#list>
    </#list>
    <#assign classRows = classRows?filter(r -> r.core) + classRows?filter(r -> !r.core)>
</#if>
<#assign emptyMappings = classRows?filter(r -> r.m.fields?size == 0)>
<#-- mapped to an extension the registry has a newer version of: the administrator updates it on the Extensions page -->
<#assign outdatedRows = classRows?filter(r -> !r.ext.latest)>
<#-- mapped to terms the installed extension doesn't define, e.g. removed in a newer version: left out when publishing (#3382) -->
<#assign undefinedTermRows = classRows?filter(r -> r.undefined?has_content)>
<#assign hasCoreMapping = classRows?filter(r -> r.core)?has_content>
<#assign dataPackageMappingsWithIssues = (isDataPackage)?then(resource.dataPackageMappings!?filter(m -> dataPackageMappingHasIssues(m)), [])>

<#-- why the next version can't be published (PublishingCheck): the sentence, a short line, where to fix it, and the
     fields or tables when it's about them -->
<#assign publishBlockers = []>
<#list publishingCheck.blockers as b>
    <#assign text><@s.text name=b.textKey/></#assign>
    <#assign shortText><@s.text name=b.shortKey/></#assign>
    <#assign hasLink = b.linkKey?has_content && (b.name() != "INVALID_METADATA" || hasValidationReport)>
    <#assign linkText><#if hasLink><@s.text name=b.linkKey/></#if></#assign>
    <#assign detail><#if b.name() == "REQUIRED_FIELDS_NOT_MAPPED"><#list missingRequiredFieldsDataPackage as key, value><br><strong>${key}</strong>: <#list value as field><code>${field.name}</code><#sep>, </#sep></#list></#list><#elseif b.name() == "MISSING_TABLES"><#list dataPackageMappingsWithMissingTable as mappingLabel><br><code>${mappingLabel}</code></#list></#if></#assign>
    <#assign publishBlockers = publishBlockers + [{"name": b.name(), "text": text, "short": shortText, "href": hasLink?then(b.link?replace("{r}", resource.shortname?url), ""), "linkText": linkText, "linkClass": b.linkClass, "detail": detail}]>
</#list>
<#assign canPublish = publishingCheck.canPublish>
<#-- the last publication run failed: the report of a failed run stays until the next run or a restart. A cancelled run
     isn't a failure -->
<#assign lastPublicationFailed = !isDeleted && report?? && report.completed && report.hasException()
    && !report.isCancelled()>

<#-- the license of the next version -->
<#macro nextLicense>
    <#if isEmlBased>
        <#if (resource.eml.parseLicenseUrl())?has_content><@shortLicense resource.eml.parseLicenseUrl()/><#else><@s.text name="manage.overview.published.licenseNotSet"/></#if>
    <#elseif !(resource.dataPackageMetadata.licenses)?has_content && !(resource.dataPackageMetadata.license)?has_content>
        <@s.text name="manage.overview.published.licenseNotSet"/>
    <#elseif resource.coreType == "camtrap-dp">
        <#list resource.dataPackageMetadata.licenses as license><#if license.scope?? && license.scope == "data">${(license.name)!}</#if></#list>
    <#elseif isColDp>
        ${(resource.dataPackageMetadata.license)!}
    </#if>
</#macro>

<#if isPublished>
    <#-- unknown when the published version has no EML, e.g. DwC-DP versions published before DwC-DP wrote one -->
    <#assign publishedLicenseUrl = isEmlBased?then(action.getLastPublishedVersionAssignedLicense(resource)!"?", "")>
    <#assign currentLicense><#if !isEmlBased><@nextLicense/><#elseif publishedLicenseUrl == "?"><@s.text name="manage.overview.published.licenseUnknown"/><#else><@shortLicense publishedLicenseUrl/></#if></#assign>
</#if>
<#assign nextLicense><@nextLicense/></#assign>

<#-- what changed since the last version -->
<#assign changeList = []>
<#if isPublished>
    <#list changedSources as src>
        <#assign c><@s.text name="manage.overview.changes.source"><@s.param>${src.name}</@s.param></@s.text></#assign>
        <#assign changeList = changeList + [c]>
    </#list>
    <#if mappingsModifiedSinceLastPublication>
        <#assign c><@s.text name="manage.overview.changes.mappings"/></#assign>
        <#assign changeList = changeList + [c]>
    </#if>
    <#if metadataModifiedSinceLastPublication>
        <#assign c><@s.text name="manage.overview.changes.metadata"/></#assign>
        <#assign changeList = changeList + [c]>
    </#if>
    <#if currentLicense?markup_string?trim != nextLicense?markup_string?trim>
        <#assign c><@s.text name="manage.overview.changes.license"><@s.param>${currentLicense?markup_string?trim}</@s.param><@s.param>${nextLicense?markup_string?trim}</@s.param></@s.text></#assign>
        <#assign changeList = changeList + [c]>
    </#if>
    <#if isStatusPending>
        <#assign c><@s.text name="manage.overview.changes.visibility"><@s.param><@s.text name="resource.status.${resource.status?lower_case}"/></@s.param><@s.param><@s.text name="resource.status.${resource.pendingStatus?lower_case}"/></@s.param></@s.text></#assign>
        <#assign changeList = changeList + [c]>
    </#if>
</#if>
<#-- sources changed but no single source shows as changed (e.g. a source was deleted) -->
<#if isPublished && sourcesModifiedSinceLastPublication && !changedSources?has_content>
    <#assign c><@s.text name="manage.overview.changes.sources"/></#assign>
    <#assign changeList = [c] + changeList>
</#if>
<#assign hasChanges = changeList?has_content>

<#-- needs attention: [level, text] -->
<#assign attention = []>
<#if !isMetadataOnly && !isDeleted>
    <#assign noData = action.noDataPublication>
    <#-- with no sources at all, "metadata only" follows from the line below -->
    <#if noData?has_content && !(noData == "metadataOnly" && !resource.sources?has_content)>
        <#assign t><@s.text name="manage.overview.attention.${noData}"/></#assign>
        <#assign attention = attention + [["warn", t]]>
    </#if>
    <#if !resource.sources?has_content>
        <#assign t><@s.text name="manage.overview.attention.noSources"/></#assign>
        <#-- a data package can't be published without sources: this line stands in for "No mappings" below -->
        <#assign attention = attention + [[isDataPackage?then("bad", "warn"), t]]>
    </#if>
    <#list unreadableSources as src>
        <#assign t><@s.text name="manage.overview.attention.unreadableSource"><@s.param>${src.name}</@s.param></@s.text></#assign>
        <#assign attention = attention + [["bad", t]]>
    </#list>
    <#-- a data package with no mappings at all already says so. Often on purpose (helper files, kept for later), so a
         grey note, not a warning -->
    <#if unmappedSources?has_content && !(isDataPackage && dataPackageMappingsMissing)>
        <#assign t><@s.text name="manage.overview.attention.unmappedSources"><@s.param>${unmappedSources?size}</@s.param></@s.text></#assign>
        <#assign attention = attention + [["note", t]]>
    </#if>
    <#-- the metadata-only line above already says so -->
    <#if !isDataPackage && resource.sources?has_content && !hasCoreMapping && !noData?has_content>
        <#assign t><@s.text name="manage.overview.attention.noCoreMapping"/></#assign>
        <#assign attention = attention + [["warn", t]]>
    </#if>
    <#list emptyMappings as r>
        <#assign t><@s.text name="manage.overview.attention.emptyMapping"><@s.param>${r.ext.title}</@s.param></@s.text></#assign>
        <#assign attention = attention + [["warn", t]]>
    </#list>
    <#-- the first source rows of each mapping, as its Result section checks them: these stop publishing -->
    <#if isDataPackage>
        <#assign resultProblems = action.getDataPackageResultProblems()>
        <#if resultProblems?has_content>
            <#assign t><@s.text name="manage.overview.attention.resultProblems"><@s.param>${resultProblems?keys?join(", ")}</@s.param></@s.text></#assign>
            <#assign attention = attention + [["bad", t]]>
        </#if>
    </#if>
    <#if undefinedTermRows?has_content>
        <#assign undefinedTermNames = []>
        <#list undefinedTermRows as r><#list r.undefined as n><#if !undefinedTermNames?seq_contains(n)><#assign undefinedTermNames = undefinedTermNames + [n]></#if></#list></#list>
        <#assign t><@s.text name="manage.overview.attention.undefinedTerms"><@s.param>${undefinedTermNames?join(", ")}</@s.param></@s.text></#assign>
        <#assign attention = attention + [["warn", t]]>
    </#if>
    <#if dataPackageMappingsWithIssues?has_content>
        <#assign t><@s.text name="manage.overview.attention.mappingIssues"><@s.param>${dataPackageMappingsWithIssues?size}</@s.param></@s.text></#assign>
        <#assign attention = attention + [["warn", t]]>
    </#if>
    <#if outdatedExtensions>
        <#assign t><@s.text name="manage.overview.attention.outdatedExtensions"/></#assign>
        <#assign attention = attention + [["warn", t]]>
    </#if>
</#if>
<#list publishBlockers as b>
    <#-- with no sources at all, "No source data yet" above already says why (same condition as that line) -->
    <#if b.name == "NO_MAPPINGS" && !isMetadataOnly && !isDeleted && !resource.sources?has_content><#continue></#if>
    <#assign attention = attention + [["bad", b.short]]>
</#list>
<#if !isDeleted && usesAutoPublishing && autoPublicationSuspendedForThisResource>
    <#assign t><@s.text name="manage.overview.attention.autopublishSuspended"/></#assign>
    <#assign attention = attention + [["bad", t]]>
</#if>
<#if !isPublished && canPublish>
    <#-- not published yet and unpublished changes are the next step, not a problem: a grey "note" -->
    <#assign t><@s.text name="manage.overview.attention.notPublished"/></#assign>
    <#assign attention = attention + [["note", t]]>
</#if>
<#if lastPublicationFailed>
    <#assign t><@s.text name="manage.overview.publication.failed"/></#assign>
    <#assign attention = attention + [["bad", t]]>
</#if>
<#if hasChanges && canPublish>
    <#assign t><@s.text name="manage.overview.attention.unpublishedChanges"/></#assign>
    <#assign attention = attention + [["note", t]]>
</#if>
<#if isDwcDp && resource.status == "REGISTERED" && !resource.dwcDpDatasetType??>
    <#assign t><@s.text name="manage.overview.attention.datasetTypeMissing"/></#assign>
    <#assign attention = attention + [["warn", t]]>
</#if>
<#assign attention = attention?filter(a -> a[0] == "bad") + attention?filter(a -> a[0] == "warn") + attention?filter(a -> a[0] == "note")>

<#-- section statuses -->
<#if !resource.sources?has_content>
    <#assign dataStatus = "off">
<#elseif unreadableSources?has_content || (isDataPackage && (dataPackageMappingsMissing || !allRequiredFieldsMappedDataPackage || dataPackageMappingsWithMissingTable?has_content))>
    <#assign dataStatus = "bad">
<#elseif emptyMappings?has_content || outdatedRows?has_content || undefinedTermRows?has_content || dataPackageMappingsWithIssues?has_content || (!isDataPackage && !hasCoreMapping)>
    <#assign dataStatus = "warn">
<#else>
    <#assign dataStatus = "ok">
</#if>
<#assign metadataStatus = (missingBasicMetadata || !validMetadata)?then("bad", "ok")>
<#-- private, public and registered are all fine; grey only marks a resource nobody else can see -->
<#if resource.status == "REGISTERED" || resource.status == "PUBLIC">
    <#assign sharingStatus = "ok">
<#else>
    <#assign sharingStatus = "off">
</#if>
<#if isDeleted>
    <#assign publicationStatus = "off">
<#elseif publishBlockers?has_content || lastPublicationFailed || (usesAutoPublishing && autoPublicationSuspendedForThisResource)>
    <#assign publicationStatus = "bad">
<#elseif !isPublished || hasChanges>
    <#assign publicationStatus = "note">
<#else>
    <#assign publicationStatus = "ok">
</#if>
