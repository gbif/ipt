[#ftl]
[#include "/WEB-INF/pages/macros/icon.ftl"]
[#assign interfaceLanguges = {
"en": "English",
"fr": "Français",
"es": "Español",
"zh": "繁體中文",
"pt": "Português",
"ja": "日本語",
"ru": "Русский"
}]

<ul class="navbar-nav">
    [#if !requestURL?has_content]
        [#assign requrl = baseURL + "?request_locale="]
    [#elseif requestURL?contains("?")]
        [#assign requrl = requestURL + "&request_locale="]
    [#else]
        [#assign requrl = requestURL + "?request_locale="]
    [/#if]
    <!-- add more languages as translations become available. -->

    <li class="nav-item dropdown">
        <a class="nav-link" href="#" id="languageDropdownLink" role="button" data-bs-toggle="dropdown" aria-expanded="false" title="[@s.text name='portal.language.title'/]">
            [@icon name="translate" class="gbif-translate-icon"/]
            [#-- in the collapsed (phone) menu the icon gets its name next to it --]
            <span class="d-lg-none ms-2">[@s.text name='portal.language.title'/]</span>
        </a>
        <ul class="dropdown-menu dropdown-menu-end dropdown-menu-light text-light fs-smaller" aria-labelledby="languageDropdownLink">
            [#list interfaceLanguges as lang, name]
                [#if lang != localeLanguage]
                    <li>
                        <a class="dropdown-item menu-link" href="${requrl}${lang}">
                            [@icon name="check" class="invisible"/]
                            ${name}
                        </a>
                    </li>
                [#else]
                    <li>
                        <a class="dropdown-item dropdown-item-active menu-link" >
                            [@icon name="check" class="text-gbif-primary"/]
                            ${name}
                        </a>
                    </li>
                [/#if]
            [/#list]
        </ul>
    </li>
</ul>
