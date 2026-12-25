/*
 * Resource overview (manage/overview.ftl): sources and mappings (open, filter, fold, add with uploads that can be
 * stopped), visibility, networks, managers, DOI and delete dialogs, the publication report, and the resource bar
 * shown once the heading has scrolled away. The page's values and texts come from window.IPT_OVERVIEW; its
 * confirmations (jConfirmAction) are set up in the page.
 */
$(document).ready(function () {
    var cfg = window.IPT_OVERVIEW;

    try {
        var tooltipTriggerList = [].slice.call(document.querySelectorAll('[data-bs-toggle="tooltip"]'))
        var tooltipList = tooltipTriggerList.map(function (tooltipTriggerEl) {
            return new bootstrap.Tooltip(tooltipTriggerEl)
        })
    } catch (err) {
        console.log("Failed to initialize tooltips")
    }

    $(".source-item").click(function (e) {
        // Ignore clicks on actions or anything inside them
        if ($(e.target).closest(".source-item-actions, .delete-source, .delete-unused-source").length) {
            return;
        }

        e.preventDefault();
        displayProcessing();
        openSourceDetails(e);
    });

    function openSourceDetails(e) {
        const $item = $(e.currentTarget).find(".source-item-link");
        const resource = $item.data("ipt-resource");
        const source = $item.data("ipt-source");
        location.href = 'source.do?r=' + resource + '&id=' + source;
    }

    $(".mapping-item").click(function (e) {
        // Ignore clicks on actions or anything inside them
        if ($(e.target).closest(".mapping-item-actions, .delete-mapping").length) {
            return;
        }

        e.preventDefault();
        displayProcessing();
        openMappingDetails(e);
    });

    function openMappingDetails(e) {
        const $row = $(e.currentTarget);

        // Try schema mapping link first, fall back to regular mapping link
        let $item = $row.find(".schema-mapping-item-link").first();
        const isSchemaMapping = $item.length > 0;
        if (!isSchemaMapping) {
            $item = $row.find(".mapping-item-link").first();
        }

        const resource = $item.data("ipt-resource");
        const extension = $item.data("ipt-extension");
        const mapping = $item.data("ipt-mapping");

        const target = isSchemaMapping ? "dataPackageMapping.do" : "mapping.do";
        location.href = target + "?r=" + resource + "&id=" + extension + "&mid=" + mapping;
    }

    $(".network-item-link").click(function (e) {
        e.preventDefault();
        openNetworkDetails(e);
    });

    function openNetworkDetails(e) {
        var networkKey = e.currentTarget.attributes["data-ipt-network-key"].nodeValue;
        location.href = cfg.portalUrl + '/network/' + networkKey;
    }

    $(".registration-item-link").click(function (e) {
        e.preventDefault();
        openRegistrationDetails(e);
    });

    function openRegistrationDetails(e) {
        location.href = cfg.portalUrl + '/dataset/' + cfg.resourceKey;
    }

    $(".published-version-item-link").click(function (e) {
        e.preventDefault();
        displayProcessing();
        openPublishedVersionDetails(e);
    });

    function openPublishedVersionDetails(e) {
        location.href = cfg.baseURL + '/resource?r=' + encodeURIComponent(cfg.shortname);
    }

    $(".next-version-item-link").click(function (e) {
        e.preventDefault();
        displayProcessing();
        openNextVersionDetails(e);
    });

    function openNextVersionDetails(e) {
        location.href = cfg.baseURL + '/resource/preview?r=' + encodeURIComponent(cfg.shortname);
    }


    // delete a registered resource: pick where, and type the shortname to delete from GBIF.org too
    (function () {
        var shortname = cfg.shortname;
        // the texts IPT.confirm() uses too (inc/menu.ftl)
        var texts = document.getElementById("dialog-confirm");
        function text(key, fallback) {
            return (texts && texts.getAttribute("data-" + key)) || fallback;
        }
        var parts = text("type", "Type {0} to confirm").split("{0}");
        var label = document.querySelector("label[for='delete-type']");
        if (!label) {
            return;
        }
        label.textContent = parts[0];
        var code = document.createElement("code");
        code.textContent = shortname;
        label.appendChild(code);
        label.appendChild(document.createTextNode(parts.slice(1).join("{0}")));

        var hintChoose = $("#delete-resource-hint").text();
        var hintType = text("hint-type", "Type the name to continue");
        function update() {
            var where = $("input[name=deleteWhere]:checked").val();
            var typed = $("#delete-type").val().trim() === shortname;
            $("#delete-type-wrap").prop("hidden", where !== "gbif");
            var why = !where ? hintChoose : (where === "gbif" && !typed ? hintType : null);
            $("#delete-resource-confirm").prop("disabled", why !== null);
            $("#delete-resource-hint").text(why || "").prop("hidden", why === null);
        }
        $("#delete-resource-modal").on("input change", update).on("show.bs.modal", function () {
            $("input[name=deleteWhere]").prop("checked", false);
            $("#delete-type").val("");
            update();
        });
        $("#delete-resource-confirm").on("click", function () {
            // sent once: a double click would post the delete twice
            $(this).prop("disabled", true);
            var where = $("input[name=deleteWhere]:checked").val();
            var target = $(where === "gbif" ? ".confirmDeletionFromIptAndGbif" : ".confirmDeletionFromIptOnly");
            // already confirmed here: skip the jConfirmAction question
            target.attr("jconfirmed", true);
            target[0].click();
        });
    })();

    // Initialize scrollspy
    IptScrollSpy.init({tocSelector: '.bd-toc nav a'});

    // room under the last section, so every section in "On this page" can scroll up under the bars, but no more than that
    (function () {
        var content = document.querySelector("#sections .bd-content");
        var last = document.getElementById("managers");
        if (!content || !last) return;
        function fitLastSection() {
            var padding = parseFloat(content.style.paddingBottom) || 0;
            var below = document.documentElement.scrollHeight - padding - (last.getBoundingClientRect().top + window.scrollY);
            var needed = window.innerHeight - (parseFloat(getComputedStyle(last).scrollMarginTop) || 0) - below;
            content.style.paddingBottom = needed > 0 ? Math.ceil(needed) + "px" : "";
        }
        // content-box changes only (cards opening, tables filtering), so setting the padding doesn't fire it again
        new ResizeObserver(fitLastSection).observe(content);
        window.addEventListener("resize", fitLastSection);
    })();

    // the publication report: toggled from the Publication card (menu, failure line), shown from the page header menu
    function setReportVisible(show) {
        $(".ov-toggle-report-text").text(show ? cfg.text.reportHide : cfg.text.reportShow);
        if (show) {
            $('#dwcaReport').fadeIn();
        } else {
            $('#dwcaReport').fadeOut();
        }
    }
    $(".ov-toggle-report").on('click', function (e) {
        e.preventDefault();
        setReportVisible(!$('#dwcaReport').is(':visible'));
    });

    $('#metadata-modal').on('show.bs.modal', function() {
        $("#emlReplace").hide();
        $("#eml-validate").hide();
        $("#emlFile").prop("value", "");
    });

    $("#emlFile").change(function() {
        var usedFileName = $("#emlFile").prop("value");
        if(usedFileName !== "") {
            $("#emlReplace").show();
            $("#eml-validate").show();
        }
    });

    $("#datapackageMetadataFile").change(function() {
        var usedFileName = $("#datapackageMetadataFile").prop("value");
        if (usedFileName !== "") {
            $("#datapackageMetadataReplace").show();
            $("#datapackage-metadata-validate").show();
            $("#datapackage-metadata-preserve-scope-metadata").show();
        }
    });

    $("#datapackageMetadataCancel").click(function (e) {
        e.preventDefault();
        $("#datapackageMetadataFile").prop("value", "");
        $("#datapackageMetadataReplace").hide();
        $("#datapackage-metadata-validate").hide();
        $("#datapackage-metadata-preserve-scope-metadata").hide();
    });

    $("#emlCancel").click(function(event) {
        event.preventDefault();
        $("#emlFile").prop("value", "");
        $("#emlReplace").hide();
        $("#eml-validate").hide();
    });

    var sourceNames = cfg.sourceNames;
    var confirmedFiles = [];

    // add new source tabs
    $(".source-type-opt").click(function (event) {
        var selectedTab = $(this);
        var selectedTabId = selectedTab[0].id;

        var fileItems = document.querySelectorAll('.fileItem');

        // inputs
        var sourceNameInput = $("#sourceName");
        var sourceTypeInput = $("#sourceType");
        var urlInput = $("#url");
        var fileInput = $("#fileInput");

        // buttons
        var addButton = $("#add");
        var clearButton = $("#clear");
        var sendButton = $("#sendButton");
        var chooseFilesButton = $("#chooseFilesButton");

        // values
        var sourceNameValue = sourceNameInput.val();

        // "check url" elements
        var urlSourceInfoBlock = $("#url-source-info-block");
        var urlSourceCheckLinkWrapper = $("#url-source-check-link-wrapper");
        var urlSourceCheckLink = $("#check-url-source-link");

        // select the clicked option of the segmented control
        $(".source-type-opt").removeClass("tab-selected").attr("aria-selected", "false");
        selectedTab.addClass("tab-selected").attr("aria-selected", "true");

        if (selectedTabId === 'tab-source-file') {
            sourceTypeInput.attr("value", "source-file");
            urlInput.hide();
            sourceNameInput.hide();
            urlInput.prop("value", "");
            chooseFilesButton.show();
            sendButton.hide();
            $(".progress-bar-container").show();
            clearButton.hide();
            addButton.attr("value", cfg.text.add);
            addButton.hide();
            urlSourceInfoBlock.hide();
            $("#url-source-each-archive-file-wrapper").hide();

            sourceNameInput.removeClass("is-invalid");
            urlInput.removeClass("is-invalid");
            $("#callout-source-exists").hide();
            $("#callout-file-upload-info").show();
        } else if (selectedTabId === 'tab-source-url') {
            sourceTypeInput.attr("value", "source-url");
            urlInput.show();
            $("#url-source-each-archive-file-wrapper").show();
            sourceNameInput.show();
            chooseFilesButton.hide();
            sendButton.hide();
            $(".progress-bar-container").hide();
            fileInput.prop("value", "");
            clearButton.show();
            addButton.attr("value", cfg.text.add);
            addButton.show();

            // display "Check URL" (namespaced: every switch to this tab binds again, replacing the last one)
            urlInput.off('input.checkUrl').on('input.checkUrl', function () {
                urlSourceInfoBlock.show();
                const value = $(this).val().trim();

                $('#url-source-size-wrapper').hide();
                $('#url-source-content-type-wrapper').hide();
                $('#url-source-check-status-wrapper').hide();
                $('#url-source-error-message-wrapper').hide();

                if (value) {
                    urlSourceCheckLinkWrapper.show();
                } else {
                    urlSourceCheckLinkWrapper.hide();
                }
            });

            // "Check URL" button
            urlSourceCheckLink.off('click.checkUrl').on('click.checkUrl', async function (e) {
                e.preventDefault();
                const url = urlInput.val().trim();
                const urlMetadata = await checkUrlMetadata(url);

                const status = urlMetadata.status;
                const contentLength = urlMetadata.contentLength;
                const contentType = urlMetadata.contentType;

                if (status === 200) {
                    $('#url-source-check-status-wrapper').show();
                    $('#url-source-check-status-success').show();
                    $('#url-source-check-status-fail').hide();
                    $('#url-source-size-wrapper').show();
                    $('#url-source-content-type-wrapper').show();
                    $("#url-source-size").text(Number.isFinite(contentLength) && contentLength >= 0 ? formatFileSize(contentLength) : "?");
                    $("#url-source-content-type").text(contentType ? contentType.split(";")[0].trim() : "?");
                } else {
                    $('#url-source-check-status-wrapper').show();
                    $('#url-source-check-status-fail').show();
                    $('#url-source-check-status-success').hide();
                    $('#url-source-error-message-wrapper').show();
                }
            });

            fileItems.forEach(function(item) {
                item.remove();
            });
            selectedFiles = [];
            confirmedFiles = []
            sourceNameInput.removeClass("is-invalid");
            urlInput.removeClass("is-invalid");

            $("#callout-file-upload-info").hide();

            if (sourceNames.includes(sourceNameValue)) {
                $("#callout-source-exists").show();
                addButton.hide();
            } else {
                $("#callout-source-exists").hide();
                addButton.show();
            }

            // set timeout - otherwise the callout remains. find out why
            setTimeout(function () {
                $("#callout-not-enough-space").hide();
            }, 100);
        } else {
            sourceTypeInput.attr("value", "source-sql");
            chooseFilesButton.hide();
            $("#url-source-each-archive-file-wrapper").hide();
            $(".progress-bar-container").hide();
            sourceNameInput.show();
            sendButton.hide();
            fileInput.prop("value", "");
            urlSourceInfoBlock.hide();
            urlInput.hide();
            urlInput.prop("value", "");
            clearButton.hide();
            addButton.attr("value", cfg.text.connect);
            addButton.show();

            fileItems.forEach(function(item) {
                item.remove();
            });
            selectedFiles = [];
            confirmedFiles = [];
            sourceNameInput.removeClass("is-invalid");
            urlInput.removeClass("is-invalid");

            $("#callout-file-upload-info").hide();

            if (sourceNames.includes(sourceNameValue)) {
                $("#callout-source-exists").show();
                addButton.hide();
            } else {
                $("#callout-source-exists").hide();
                addButton.show();
            }
            // set timeout - otherwise the callout remains. find out why
            setTimeout(function () {
                $("#callout-not-enough-space").hide();
            }, 100);
        }
    });

    $("#btn-confirm-source-overwrite").on("click", function (e) {
        e.preventDefault();
        $("#callout-source-exists").hide();
        $("#add").show();
    });

    $("#url").on("input", function() {
        var urlValue = $(this).val();

        if (urlValue) {
            $(this).removeClass("is-invalid");
        }
    });


    $("#sourceName").on("input", function() {
        var sourceNameValue = $(this).val();

        if (sourceNameValue) {
            $(this).removeClass("is-invalid");
        }

        if (sourceNames.includes(sourceNameValue)) {
            $("#callout-source-exists").show();
            $("#add").hide();
        } else {
            $("#callout-source-exists").hide();
            $("#add").show();
        }
    });

    var sendButton = $("#sendButton");

    $("#manager").change(function (e) {
        var manager = this.options[e.target.selectedIndex].value;

        if (manager) {
            $("#add-manager").show();
        } else {
            $("#add-manager").hide();
        }
    });

    $("#network").change(function (e) {
        var network = this.options[e.target.selectedIndex].value;
        if (network) {
            $("#add-network").show();
            // OBIS network key (show callout)
            if (network === "2b7c7b4f-4d4f-40d3-94de-c28b6fa054a6") {
                $("#obis-network-validation-notification").show();
            } else {
                $("#obis-network-validation-notification").hide();
            }
        } else {
            $("#add-network").hide();
            $("#obis-network-validation-notification").hide();
        }
    });

    $("#clear").click(function(event) {
        event.preventDefault();

        var progressBars = document.getElementsByClassName("progress-bar");
        var progressStatuses = document.getElementsByClassName("progress-bar-status");

        for (var i = 0; i < progressBars.length; i++) {
          var progressBar = progressBars[i];
          progressBar.style.width = "0%";
        }

        for (var j = 0; j < progressStatuses.length; j++) {
          var progressStatus = progressStatuses[j];
          progressStatus.innerText = "";
        }

        $("#url").prop("value", "");
        $("#url-source-info-block").hide();
        $("#sourceName").prop("value", "");
        $("#eachArchiveFile").prop("checked", false);
        $("#callout-source-exists").hide();
        $("#add").show();
    });

    $(function() {
        $('.icon-validate').tooltip();
    });

    // load a preview of the mapping into the wide preview dialog
    $(".peekBtn").click(function(e) {
        e.preventDefault();
        var addressValue = $(this).attr("href");
        $("#peek-modal-title").text($(this).attr("data-name") || "");
        var content = $("#peek-modal-content").empty();
        displayProcessing();
        content.load(addressValue, function (response, status, xhr) {
            // the session expired: open the overview, which goes to login and returns there
            if (xhr.status === 401) {
                window.location.href = cfg.overviewUrl;
                return;
            }
            if (status === "error") {
                // load() inserts nothing on an error status. 400/404 carry the message from peek.ftl,
                // other errors have no fragment to show
                content.html(xhr.status === 400 || xhr.status === 404 ? response
                    : $('<div class="alert alert-danger fs-smaller-2" role="alert"></div>')
                        .text(cfg.text.error + ' (' + xhr.status + ')'));
            }
            hideProcessing();
            $("#peek-modal").modal("show");
        });
    });

    $('#makePublic').click(function (e) {
        e.preventDefault();
        showMakePublicModal();
    });

    $('#makePrivate').click(function (e) {
        e.preventDefault();
        showMakePrivateModal();
    });

    $('#cancelVisibilityChange').click(function (e) {
        e.preventDefault();
        showCancelVisibilityChangeModal();
    });

    // make public modal window
    function showMakePublicModal() {
        var dialogWindow = $("#make-public-modal");
        dialogWindow.modal('show');

        var radioValue = $('input[name=makePublicOptions]:checked').val();

        // show input depending on which radio is selected
        if (radioValue === "makePublicImmediately") {
            $("#makePublicDateTime").hide();
            $("#makePublicDateTimeWrapper").hide();
        } else if (radioValue === "makePublicAtDate") {
            $("#makePublicDateTimeWrapper").show();
            $("#makePublicDateTime").show();
        }
    }

    // make public modal window
    function showMakePrivateModal() {
        var dialogWindow = $("#make-private-modal");
        dialogWindow.modal('show');
    }

    function showCancelVisibilityChangeModal() {
        var dialogWindow = $("#cancel-visibility-change-modal");
        dialogWindow.modal('show');
    }

    // hide/show input on radio change
    $('input[name=makePublicOptions]').on('change', function() {
        var radioValue = $('input[name=makePublicOptions]:checked').val();

        if (radioValue === "makePublicImmediately") {
            $("#makePublicDateTime").hide();
            $("#makePublicDateTimeWrapper").hide();
        } else if (radioValue === "makePublicAtDate") {
            $("#makePublicDateTimeWrapper").show();
            $("#makePublicDateTime").show();
        }
    });

    // erase makePublicDateTime before submit in case of 'make public immediately'
    $("#make-public-modal-form").one('submit', function (e) {
        e.preventDefault();

        var radioValue = $('input[name=makePublicOptions]:checked').val();
        if (radioValue === "makePublicImmediately") {
            $("#makePublicDateTime").val("");
        }

        $(this).submit();
    });

    $("#make-private-modal-form").one('submit', function (e) {
        e.preventDefault();
        $(this).submit();
    });

    async function checkUrlMetadata(url) {
        const res = await fetch(cfg.baseURL + '/manage/urlMetadata?url=' + encodeURIComponent(url));
        return await res.json();
    }

    // validate add source form (for URL and SQL) and submit data
    $("#add").on("click", function (e) {
        e.preventDefault();

        var sourceType = $("#sourceType").val();
        var sourceNameInput = $("#sourceName");
        var urlInput = $("#url");
        var sourceNameValue = sourceNameInput.val();
        var form = $("#addSourceForm")[0];

        if (sourceType === 'source-sql') {
            if (!sourceNameValue) {
                sourceNameInput.addClass("is-invalid");
            } else {
                $('#source-data-modal').modal('hide');
                displayProcessing();
                form.submit();
            }
        } else if (sourceType === 'source-url') {
            var urlValue = urlInput.val();
            var invalid = false;

            if (!sourceNameValue) {
                sourceNameInput.addClass("is-invalid");
                invalid = true;
            }

            if (!urlValue) {
                urlInput.addClass("is-invalid");
                invalid = true;
            }

            if (!invalid) {
                $('#source-data-modal').modal('hide');
                displayProcessing();
                form.submit();
            }
        }
    });

    // Action modals
    function showAddSourceModal() {
        var dialogWindow = $("#source-data-modal");
        dialogWindow.modal('show');
    }

    $("#add-source-button").on('click', function (e) {
        // the openers are links (href="#..."): open the dialog without jumping in the page
        e.preventDefault();
        showAddSourceModal();
    });

    function showAddMappingModal() {
        var dialogWindow = $("#mapping-modal");
        dialogWindow.modal('show');
    }

    // "Add mapping" starts with no source chosen (or the only one), "Map to..." on a source row with that source;
    // Add needs a source
    function setAddMappingSource(name) {
        var $src = $('#add-mapping-source');
        $src.val(name || $src.attr('data-default') || '').trigger('change.select2');
        $('#add-mapping-submit').prop('disabled', !$src.val());
    }
    $('#add-mapping-source').on('change', function () {
        $('#add-mapping-submit').prop('disabled', !$(this).val());
    });

    // under "Map to": the chosen core type or extension's description and a link to all its terms
    function showChosenExtension() {
        var option = $('#rowType option:selected');
        $('#add-mapping-ext').prop('hidden', !option.length);
        if (!option.length) return;
        $('#add-mapping-ext-desc').text(option.attr('data-description') || '');
        $('#add-mapping-ext-link').attr('href', 'extension.do?id=' + encodeURIComponent(option.val()));
    }
    $('#rowType').on('change', showChosenExtension);
    showChosenExtension();

    $("#add-mapping-button").on('click', function (e) {
        e.preventDefault();
        setAddMappingSource(null);
        showAddMappingModal();
    });

    function showMetadataModal() {
        var dialogWindow = $("#metadata-modal");
        dialogWindow.modal('show');
    }

    $("#upload-metadata-button").on('click', function (e) {
        e.preventDefault();
        showMetadataModal();
    });

    function showVisibilityDisabledModal() {
        var dialogWindow = $("#visibility-disabled-modal");
        dialogWindow.modal('show');
    }

    $("#show-visibility-disabled-modal").on('click', showVisibilityDisabledModal);

    // Register: first asks what registering will do, as it depends on the alternative identifiers: create a new
    // GBIF dataset, replace an existing one, or nothing (with the reason). The dialog then asks about exactly that,
    // and the key of the dataset to replace goes with the form: registration refuses to replace any other.
    $('.confirmRegistration').on('click', function (e) {
        var button = this;
        if (button.hasAttribute('data-confirmed')) {
            button.removeAttribute('data-confirmed');
            return;
        }
        e.preventDefault();
        // the identifiers check stops registration: the checklist says why, as for the other requirements
        if (button.hasAttribute('data-blocked')) {
            openRegistrationChecks();
            return;
        }
        if (button.getAttribute('aria-busy') === 'true') {
            return;
        }
        button.setAttribute('aria-busy', 'true');
        fetchRegistrationCheck()
            .then(function (check) {
                button.removeAttribute('aria-busy');
                return IPT.confirm(registrationDialog(check)).then(function (result) {
                    if (!result) {
                        return;
                    }
                    button.form.querySelector('[name=replaceDatasetKey]').value =
                        check.outcome === 'REPLACE' ? check.dataset.key : '';
                    if (cfg.registration.select) {
                        $(cfg.registration.select.target).val(result.select);
                    }
                    button.setAttribute('data-confirmed', 'true');
                    button.click();
                    displayProcessing();
                });
            });
    });

    function fetchRegistrationCheck() {
        return fetch(cfg.baseURL + '/manager-api/registration-check?r=' + encodeURIComponent(cfg.shortname),
            {headers: {'Accept': 'application/json'}})
            .then(function (response) {
                return response.ok ? response.json() : null;
            })
            .catch(function () {
                return null;
            })
            .then(function (check) {
                return check && check.outcome ? check : {outcome: 'UNAVAILABLE'};
            });
    }

    function openRegistrationChecks() {
        var checks = document.getElementById('registration-checks');
        if (checks) {
            checks.open = true;
            checks.scrollIntoView({behavior: 'smooth', block: 'center'});
        }
    }

    // the identifiers row of the registration checklist: the registry is asked after the page has loaded. If the
    // identifiers stop registration, the row moves up with the reason, the summary counts it as missing and Register
    // opens the checklist instead of the dialog. Without a publishing organisation there's nothing to check them
    // against: the row goes, the organisation's row says what's missing
    var identifiersRow = document.getElementById('identifiers-check');
    if (identifiersRow) {
        fetchRegistrationCheck().then(function (check) {
            var t = cfg.registration;
            var list = identifiersRow.parentNode;
            var summary = document.querySelector('#registration-checks > summary');
            var updateSummary = function () {
                var failed = list.querySelectorAll('li.no').length;
                if (summary) {
                    if (failed) {
                        summary.textContent = format(t.checksMissing, [failed, list.querySelectorAll('li').length]);
                    } else if (list.querySelector('li.unavailable')) {
                        // nothing missing, but the identifiers are unknown: Register checks them again
                        summary.innerHTML = t.checksReadyUnchecked;
                    } else {
                        summary.innerHTML = t.checksReady;
                    }
                }
            };
            if (check.outcome === 'NO_ORGANISATION') {
                identifiersRow.remove();
                updateSummary();
                return;
            }
            var detail = identifiersRow.querySelector('.ov-small');
            var icon = identifiersRow.querySelector('.material-icon');
            var setIcon = function (html) {
                var wrap = document.createElement('span');
                wrap.innerHTML = html;
                icon.replaceWith(wrap.firstElementChild);
            };
            identifiersRow.classList.remove('pending');
            if (check.outcome === 'NEW_DATASET') {
                identifiersRow.classList.add('ok');
                setIcon(t.iconCheck);
                detail.remove();
            } else if (check.outcome === 'REPLACE') {
                identifiersRow.classList.add('ok');
                setIcon(t.iconCheck);
                detail.innerHTML = format(t.identifiersConnects, [datasetLink(check.dataset)]);
            } else if (check.outcome === 'BLOCKED') {
                identifiersRow.classList.add('no');
                setIcon(t.iconClose);
                detail.innerHTML = check.reason || '';
                // failed checks first, as the page lists them
                list.prepend(identifiersRow);
                var register = document.getElementById('register-resource-button');
                if (register) {
                    register.setAttribute('data-blocked', 'true');
                    register.classList.add('ov-blocked');
                    register.title = t.registerBlocked;
                }
            } else {
                identifiersRow.classList.add('pending', 'unavailable');
                setIcon(t.iconWarning);
                detail.textContent = t.identifiersUnavailable;
            }
            updateSummary();
        });
    }

    function datasetLink(d) {
        return '<a href="' + escapeHtml(cfg.portalUrl + '/dataset/' + d.key) + '" target="_blank" rel="noopener">'
            + escapeHtml(d.title || d.key) + '</a>';
    }

    function registrationDialog(check) {
        var t = cfg.registration;
        if (check.outcome === 'NEW_DATASET') {
            return {tone: 'info', title: t.title, text: t.text, confirm: t.register,
                agreement: t.agreement, select: t.select || undefined};
        }
        if (check.outcome === 'REPLACE') {
            var d = check.dataset;
            var link = datasetLink(d);
            var text = format(t.replaceText,
                ['<code>' + escapeHtml(d.key) + '</code>', link, escapeHtml(d.publishingOrganizationTitle || '')]);
            if (d.installationTitle) {
                text += ' ' + format(t.replaceInstallation, [escapeHtml(d.installationTitle)]);
            }
            text += '<br><br>' + t.replaceEffect;
            return {tone: 'warn', title: t.replaceTitle, text: text, confirm: t.replace,
                agreement: t.agreement, select: t.select || undefined};
        }
        if (check.outcome === 'BLOCKED') {
            return {tone: 'warn', title: t.blockedTitle, text: check.reason || '',
                confirm: t.register, blocked: t.blockedHint};
        }
        return {tone: 'warn', title: t.blockedTitle, text: t.unavailable, confirm: t.register,
            blocked: t.unavailableHint};
    }

    // {0}, {1} in a translated text replaced by the values, which are HTML already
    function format(text, values) {
        return String(text).replace(/\{(\d+)\}/g, function (match, i) {
            return values[i] !== undefined ? values[i] : match;
        });
    }

    function escapeHtml(s) {
        return String(s).replace(/[&<>"']/g, function (c) {
            return {"&": "&amp;", "<": "&lt;", ">": "&gt;", "\"": "&quot;", "'": "&#39;"}[c];
        });
    }

    // networks come from the registry, which can be slow: fetched after the page has loaded, not while it is
    // built. The row in the sharing section lists the resource's networks, the dialog the others.
    var networksUrl = cfg.baseURL + '/manager-api/networks?r=' + encodeURIComponent(cfg.shortname);

    function fetchNetworks(all) {
        return fetch(networksUrl + (all ? '&all=true' : ''), {headers: {'Accept': 'application/json'}})
            .then(function (response) {
                return response.ok ? response.json() : {available: false};
            })
            .catch(function () {
                return {available: false};
            });
    }

    function showResourceNetworks(data) {
        var row = document.getElementById('resource-networks');
        var tpl = document.getElementById('resource-network-tpl');
        if (!row || !tpl) {
            return;
        }
        row.textContent = '';
        row.classList.remove('text-muted');
        if (!data.available) {
            row.textContent = cfg.text.networksLoadFailed;
            return;
        }
        var list = data.resourceNetworks || [];
        if (list.length === 0) {
            row.textContent = cfg.text.none;
            return;
        }
        list.forEach(function (n) {
            var pill = tpl.content.firstElementChild.cloneNode(true);
            var links = pill.querySelectorAll('a');
            links[0].href = cfg.portalUrl + '/network/' + encodeURIComponent(n.key);
            links[0].textContent = n.name || n.key;
            links[1].href = 'resource-deleteNetwork.do?r=' + encodeURIComponent(cfg.shortname) + '&id=' + encodeURIComponent(n.key);
            row.appendChild(pill);
            row.appendChild(document.createTextNode(' '));
        });
    }

    if (document.getElementById('resource-networks')) {
        fetchNetworks(false).then(showResourceNetworks);
    }

    // the dialog's list is fetched once; a failed fetch is tried again when the dialog is next opened
    var networksLoaded = false;
    var networksLoading = false;

    function loadPotentialNetworks() {
        if (networksLoaded || networksLoading || !document.getElementById('networks-select')) {
            return;
        }
        networksLoading = true;
        $("#networks-loading").show();
        $("#networks-unavailable, #networks-empty, #networks-select").hide();
        fetchNetworks(true).then(function (data) {
            networksLoading = false;
            $("#networks-loading").hide();
            if (!data.available) {
                $("#networks-unavailable").show();
                return;
            }
            networksLoaded = true;
            showResourceNetworks(data);
            var list = data.potentialNetworks || [];
            if (list.length === 0) {
                $("#networks-empty").show();
                return;
            }
            var select = $("#network");
            list.forEach(function (n) {
                select.append(new Option(n.name || n.key, n.key));
            });
            $("#networks-select").show();
        });
    }

    function showAddNetworkModal() {
        var dialogWindow = $("#networks-modal");
        dialogWindow.modal('show');
        loadPotentialNetworks();
    }

    $("#add-network-button").on('click', function (e) {
        e.preventDefault();
        showAddNetworkModal();
    });

    $(".change-dwc-dp-dataset-type-button").on('click', function (e) {
        e.preventDefault();
        $("#dwc-dp-dataset-type-modal").modal('show');
    });

    $("#registeredDwcDpDatasetType").change(function () {
        if (this.value) {
            $("#update-dwc-dp-dataset-type").show();
        } else {
            $("#update-dwc-dp-dataset-type").hide();
        }
    });

    function showAddManagerModal() {
        var dialogWindow = $("#managers-modal");
        dialogWindow.modal('show');
    }

    $("#add-manager-button").on('click', function (e) {
        e.preventDefault();
        showAddManagerModal();
    });

    $("#reserve-doi").on("click", function (e) {
        e.preventDefault();
        showReserveDoiModal();
    });

    function showReserveDoiModal() {
        var dialogWindow = $("#reserve-doi-modal");
        dialogWindow.modal('show');
    }

    const uploadStatus = sessionStorage.getItem("uploadStatus");

    if (uploadStatus === "success") {
        showSourceCreatedSuccessfullyInfoWindow();
        showCarriedOverUploadWarnings();
        sessionStorage.removeItem("uploadStatus");
    } else if (uploadStatus === "fail") {
        console.log("upload failed");
        sessionStorage.removeItem("uploadStatus");
    }

    // Warnings picked up from the final response document of an XHR-driven source upload (see
    // uploadFile() below) don't otherwise survive the widget's own window.location.reload(), since
    // by the time that reload's request reaches the server, RedirectMessageInterceptor has already
    // handed them off (and cleared them from the session) to the page the XHR silently followed.
    function showCarriedOverUploadWarnings() {
        var raw = sessionStorage.getItem("uploadWarnings");
        sessionStorage.removeItem("uploadWarnings");
        if (!raw) {
            return;
        }

        var warnings;
        try {
            warnings = JSON.parse(raw);
        } catch (e) {
            return;
        }

        var container = document.getElementById("action-alerts");
        if (!container || !warnings || !warnings.length) {
            return;
        }

        // one alert, the other warnings collapsed under the first, like action_alerts_list.ftl
        var alertDiv = document.createElement("div");
        alertDiv.className = "alert alert-warning alert-dismissible fade show d-flex";
        alertDiv.setAttribute("role", "alert");
        alertDiv.innerHTML =
            '<div class="me-3">' + cfg.icons.warning + '</div>' +
            '<div class="overflow-x-hidden pt-1"><span></span></div>' +
            '<button type="button" class="btn-close" data-bs-dismiss="alert" aria-label="Close"></button>';
        alertDiv.querySelector("span").textContent = warnings[0];
        if (warnings.length > 1) {
            var more = document.createElement("details");
            more.className = "alert-more mt-1";
            more.innerHTML =
                '<summary class="fs-smaller"></summary>' +
                '<ul class="mt-1 mb-0 ps-3"></ul>';
            more.querySelector("summary").append(cfg.text.moreWarnings.replace("{0}", warnings.length - 1));
            warnings.slice(1).forEach(function (text) {
                var item = document.createElement("li");
                item.textContent = text;
                more.querySelector("ul").appendChild(item);
            });
            alertDiv.querySelector(".overflow-x-hidden").appendChild(more);
        }
        container.appendChild(alertDiv);

        window.scrollTo({ top: 0, behavior: "smooth" });
    }

    function showSourceCreatedSuccessfullyInfoWindow() {
        const templateOneSource = cfg.text.sourceCreated;
        const templateMultipleSources = cfg.text.sourcesCreated;
        const files = sessionStorage.getItem("uploadedFiles");
        sessionStorage.removeItem("uploadedFiles");

        var message;
        if (files.includes(",")) {
            message = templateMultipleSources.replace("{0}", files);
        } else {
            message = templateOneSource.replace("{0}", files);
        }

        $("#sources-created-successfully-info .message").html(message);

        $("#sources-created-successfully-info").fadeIn(200, function () {
            window.scrollTo({ top: 0, behavior: "smooth" });
        });
    }

    var selectedFiles = [];

    $("#chooseFilesButton").on("click", function (e) {
        e.preventDefault();
        $("#fileInput").click();
    });

    function addSelectedFiles(files) {
        selectedFiles = selectedFiles.concat(Array.from(files));
        refreshFileList();

        if (selectedFiles.length > 0) {
            sendButton.show();
        } else {
            sendButton.hide();
        }
    }

    $("#fileInput").on("change", function () {
        addSelectedFiles(this.files);
    });

    // files dropped on the "Choose files" area are added like chosen ones
    $("#chooseFilesButton").on("dragenter dragover", function (e) {
        e.preventDefault();
        $(this).addClass("is-over");
    }).on("dragleave dragend", function (e) {
        if (!this.contains(e.relatedTarget)) {
            $(this).removeClass("is-over");
        }
    }).on("drop", function (e) {
        e.preventDefault();
        $(this).removeClass("is-over");
        var files = e.originalEvent.dataTransfer && e.originalEvent.dataTransfer.files;
        if (files && files.length) {
            addSelectedFiles(files);
        }
    });

    // The file uploads in flight (#3264). While they run, closing the dialog (Cancel, the close button, Esc or a
    // click outside) doesn't close it: it asks whether to stop the upload, so a slip doesn't lose a long upload.
    // A file the server already has (iptSent) is being processed there, which the browser can't stop: it is still
    // added, so the dialog says so rather than pretending it was cancelled.
    var activeUploads = [];
    var uploadsCancelled = false;

    function runningUploads() {
        return activeUploads.filter(function (xhr) {
            return xhr.readyState !== XMLHttpRequest.DONE;
        });
    }

    var sourceDialogFooter = $("#source-data-modal .modal-footer");

    function showStopPrompt(withProcessing) {
        $("#upload-stop-processing").prop("hidden", !withProcessing);
        sourceDialogFooter.children().not("#upload-stop-prompt").addClass("d-none");
        $("#upload-stop-prompt").css("display", "flex");
        $("#upload-keep").trigger("focus");
    }

    function hideStopPrompt() {
        $("#upload-stop-prompt").hide();
        sourceDialogFooter.children().not("#upload-stop-prompt").removeClass("d-none");
    }

    // asks to stop the upload, or, once every file is on the server, says that processing can't be stopped;
    // returns whether there was anything left to stop
    function askToStopUploads() {
        var running = runningUploads();
        var sending = running.filter(function (xhr) {
            return !xhr.iptSent;
        });
        if (sending.length === 0) {
            // everything is on the server: nothing to stop, the dialog closes itself when processing is done
            hideStopPrompt();
            $("#upload-processing-note").prop("hidden", false);
            return false;
        }
        showStopPrompt(sending.length < running.length);
        return true;
    }

    $("#source-data-modal").on("hide.bs.modal", function (e) {
        if (runningUploads().length === 0 || uploadsCancelled) {
            return;
        }
        // only processing left and the note already said so: the dialog closes, the requests go on, and the page
        // reloads with the "Source created" message when they are done
        var processingNote = document.getElementById("upload-processing-note");
        var sending = runningUploads().filter(function (xhr) {
            return !xhr.iptSent;
        });
        if (sending.length === 0 && !processingNote.hidden) {
            return;
        }
        e.preventDefault();
        askToStopUploads();
    });

    $("#upload-keep").on("click", hideStopPrompt);

    $("#upload-stop").on("click", function () {
        // the last file may have reached the server while the question was open
        if (!askToStopUploads()) {
            return;
        }
        uploadsCancelled = true;
        runningUploads().forEach(function (xhr) {
            if (!xhr.iptSent) {
                xhr.abort();
            }
        });
        sessionStorage.removeItem("uploadStatus");
        sessionStorage.removeItem("uploadedFiles");
        sessionStorage.removeItem("uploadWarnings");
        // shows the files that were already added, and opens a fresh dialog next time
        window.location.reload();
    });

    $("#sendButton").on("click", async function () {
        $(this).addClass("clicked");
        $(this).hide();

        var fileItems = document.querySelectorAll(".fileItem");
        var promises = [];
        var fileNamesConcatenated = "";

        // hide remove buttons - already submitted
        var removeButtons = document.querySelectorAll(".removeButton");
        removeButtons.forEach(function(button) {
            button.style.display = "none";
        });

        for (var i = 0; i < selectedFiles.length; i++) {
            var file = selectedFiles[i];
            var fileItem = fileItems[i];

            if (fileNamesConcatenated) {
                fileNamesConcatenated += ", ";
            }
            fileNamesConcatenated += file.name;

            promises.push(uploadFile(file, i, fileItem));
        }

        try {
            var results = await Promise.all(promises);
            var allWarnings = results.flat().filter(Boolean);

            sessionStorage.setItem("uploadStatus", "success");
            sessionStorage.setItem("uploadedFiles", fileNamesConcatenated);
            if (allWarnings.length > 0) {
                sessionStorage.setItem("uploadWarnings", JSON.stringify(allWarnings));
            }
            closeModal();
            window.location.reload();
        } catch (error) {
            if (uploadsCancelled) {
                // the dialog was closed, and the page is reloading
                return;
            }
            sessionStorage.setItem("uploadStatus", "fail");
            console.log(error);
        }
    });

    function refreshFileList() {
        var fileListContainer = document.getElementById("fileList");
        fileListContainer.innerHTML = "";

        totalFilesSize = 0;

        for (var i = 0; i < selectedFiles.length; i++) {
            var file = selectedFiles[i];
            totalFilesSize += file.size;
            addFileItem(file, i);
        }
    }

    var totalFreeSpace = cfg.usableSpace;
    var totalFilesSize = 0;

    function addFileItem(file, index) {
        // create file item div with index attribute
        var fileItem = document.createElement("div");
        fileItem.className = "fileItem";
        fileItem.setAttribute("data-file-index", index)

        // create file inner div
        var fileItemInner = document.createElement("div");
        fileItemInner.className = "fileItem-inner"
        fileItem.appendChild(fileItemInner);

        // create additional divs: info, meta, name
        var fileInfo = document.createElement("div");
        fileInfo.className = "fileInfo";
        var fileMeta = document.createElement("div");
        fileMeta.className = "fileMeta";
        var fileName = document.createElement("div");
        fileName.className = "fileName";

        // extract file name without extension - check source already exist
        var fileNameWithoutExtension = file.name.substring(0, file.name.lastIndexOf('.'));
        var fileNameWithoutSpaces = fileNameWithoutExtension.replace(/\s/g, "");

        // file error div
        var fileError = document.createElement("div");
        fileError.className = "fileError";
        fileError.setAttribute('data-index', index)

        // file status div
        var fileStatus = document.createElement("div");
        fileStatus.className = "fileStatus";

        // set file name and file size
        fileName.innerText = file.name;
        fileStatus.innerText = formatFileSize(file.size);

        // make sure source with the name does not exist (case-insensitive check)
        var isSourceAlreadyExist = sourceNames.includes(fileNameWithoutSpaces.toLowerCase());

        const ACCEPTED_FILE_NAMES = /^[\w.\-\s()]+$/;

        function isValidString(input) {
            return ACCEPTED_FILE_NAMES.test(input);
        }

        var isFileNameInvalid = !isValidString(file.name);
        var isFileSizeTooBig = file.size > 10000000000;
        var isSourceAlreadyExistOrRepeated = isSourceAlreadyExist && !confirmedFiles.includes(fileNameWithoutSpaces);
        var displayWarning = isFileNameInvalid || isFileSizeTooBig || isSourceAlreadyExistOrRepeated;

        if (isFileNameInvalid) {
            fileError.innerText = cfg.text.fileNameInvalid;
        } else if (isFileSizeTooBig) {
            fileError.innerText = cfg.text.fileTooBig;
        } else if (isSourceAlreadyExistOrRepeated) {
            fileError.innerText = cfg.text.sameName;

            var confirmOverwriteLink = document.createElement("a");
            confirmOverwriteLink.id = 'confirmOverwriteSourceFileLink-' + index;
            confirmOverwriteLink.className = 'confirmOverwriteSourceFileLink custom-link';
            confirmOverwriteLink.href = '#';
            confirmOverwriteLink.textContent = 'Confirm';
            confirmOverwriteLink.setAttribute('data-index', index)
            fileError.appendChild(confirmOverwriteLink);
        }

        // create "done" icon
        var fileDoneIcon = document.createElement("div");
        fileDoneIcon.className = "fileDoneIcon";
        fileDoneIcon.innerHTML = cfg.icons.check;

        // create "error/warning" icon
        var fileWarningIcon = document.createElement("div");
        fileWarningIcon.className = "fileWarningIcon";
        fileWarningIcon.innerHTML = cfg.icons.error;

        // link divs
        fileMeta.appendChild(fileName);
        fileMeta.appendChild(fileStatus);
        if (displayWarning) {
            fileMeta.appendChild(fileError);
            fileDoneIcon.style.visibility = "hidden";
            fileDoneIcon.style.display = "none";
            fileWarningIcon.style.visibility = "visible";
            fileWarningIcon.style.display = "block";
        }
        fileInfo.appendChild(fileDoneIcon);
        fileInfo.appendChild(fileWarningIcon);
        fileInfo.appendChild(fileMeta);

        // create progress bar divs
        var progressBar = document.createElement("div");
        progressBar.className = "progressBar";
        var progressBarValue = document.createElement("div");
        progressBarValue.className = "progressBar-value";
        progressBar.appendChild(progressBarValue);

        // create remove button and its icon
        var removeButton = document.createElement("button");
        removeButton.className = "removeButton";

        removeButton.addEventListener("click", function () {
            var index = selectedFiles.indexOf(file);
            if (index > -1) {
                selectedFiles.splice(index, 1);

                var fileNameWithoutExtension = file.name.substring(0, file.name.lastIndexOf('.')).replace(/\s/g, "");
                var fileNameIndex = confirmedFiles.indexOf(fileNameWithoutExtension.toLowerCase());
                if (fileNameIndex > -1) {
                    confirmedFiles.splice(fileNameIndex, 1);
                }

                refreshFileList();
            }
        });

        // icon for the remove button: the Material delete icon from the sprite (its URL is on #dialog-confirm, inc/menu.ftl)
        var xIcon = document.createElementNS("http://www.w3.org/2000/svg", "svg");
        var xIconUse = document.createElementNS("http://www.w3.org/2000/svg", "use");
        var sprite = (document.getElementById("dialog-confirm") || {getAttribute: function () { return null; }}).getAttribute("data-icons");
        xIcon.setAttribute("class", "icon-button-svg");
        xIcon.setAttribute("focusable", "false");
        xIcon.setAttribute("aria-hidden", "true");
        xIconUse.setAttribute("href", (sprite || "") + "#delete");
        xIcon.appendChild(xIconUse);

        removeButton.appendChild(xIcon);

        removeButton.addEventListener("click", function () {
            fileItem.remove();
        });

        var fileCommands = document.createElement("div");
        fileCommands.className = "fileCommands";
        fileCommands.appendChild(removeButton);

        fileItemInner.appendChild(fileInfo);
        fileItem.appendChild(progressBar);
        fileItemInner.appendChild(fileCommands);

        document.getElementById("fileList").appendChild(fileItem);
    }

    async function uploadFile(file, fileIndex, fileItem) {
        return new Promise(function (resolve, reject) {
            var fileMeta = fileItem.querySelector(".fileMeta");
            var progressBar = fileItem.querySelector(".progressBar-value");
            var fileDoneIcon = fileItem.querySelector(".fileDoneIcon");
            var fileWarningIcon = fileItem.querySelector(".fileWarningIcon");
            var fileStatus = fileItem.querySelector(".fileStatus");
            var failed = false;

            // the message under the file, with the warning icon instead of the done icon
            function showFileError(message) {
                failed = true;
                var fileError = document.createElement("div");
                fileError.className = "fileError";
                fileError.setAttribute('data-index', fileIndex);
                fileError.innerText = message;
                fileMeta.appendChild(fileError);

                fileDoneIcon.style.visibility = "hidden";
                fileDoneIcon.style.display = "none";
                fileWarningIcon.style.visibility = "visible";
                fileWarningIcon.style.display = "block";
            }

            var formData = new FormData();
            formData.append("r", cfg.shortname);
            formData.append("sourceType", "source-file");
            formData.append("validate", false);
            formData.append("add", "Add");
            formData.append("file", file);

            var xhr = new XMLHttpRequest();
            activeUploads.push(xhr);
            xhr.open("POST", "addsource.do", true);
            xhr.setRequestHeader(IPT_CSRF.header, IPT_CSRF.token());
            // an expired session then gets a 401 instead of the login page, which would look like success
            xhr.setRequestHeader("X-Requested-With", "XMLHttpRequest");

            // Prevent automatic redirection by setting responseType to 'document'
            xhr.responseType = 'document';

            xhr.onload = function () {
                if (xhr.status >= 300 && xhr.status < 400) {
                    // Redirection detected, handle it manually
                    var redirectUrl = xhr.getResponseHeader("Location");
                    if (redirectUrl) {
                        // Optional: Navigate to the redirect URL manually
                        window.location.href = redirectUrl;
                    }
                } else {
                    // the session expired: open the overview, which goes to login and returns there
                    if (xhr.status === 401) {
                        window.location.href = cfg.overviewUrl;
                        reject(new Error("Session expired"));
                        return;
                    }

                    // Process the error response: the message of a rejected file, a file too large for a proxy in
                    // front of the IPT (413, #2838), or any other failed request (e.g. 403 for a missing CSRF
                    // token), which has no message of its own
                    var errorMessage = xhr.getResponseHeader("X-Error-Message");
                    if (!errorMessage && xhr.status === 413) {
                        errorMessage = cfg.text.uploadTooLarge;
                    } else if (!errorMessage && xhr.status !== 200) {
                        errorMessage = cfg.text.error + ' (' + xhr.status + ')';
                    }

                    if (errorMessage) {
                        showFileError(errorMessage);
                        reject(new Error(errorMessage)); // Reject with the error message
                        return;
                    }

                    // The XHR silently followed the addsource -> ... -> resource.do redirect chain,
                    // so xhr.response is the final page's parsed document. Any action warnings that
                    // survived that chain (e.g. "embedded line breaks removed") are rendered into it
                    // by action_alerts.ftl - grab them now, because they'll be gone from the session
                    // by the time our own window.location.reload() below asks for the page again.
                    var fileWarnings = [];
                    try {
                        var finalDoc = xhr.response;
                        if (finalDoc && typeof finalDoc.querySelectorAll === "function") {
                            // each warning: the first of the alert, and the others collapsed under it
                            finalDoc.querySelectorAll("#action-alerts .alert-warning .overflow-x-hidden > span, "
                                + "#action-alerts .alert-warning .alert-more li").forEach(function (el) {
                                var text = el.textContent.trim();
                                if (text) {
                                    fileWarnings.push(text);
                                }
                            });
                        }
                    } catch (e) {
                        console.warn("Could not read warnings from upload response:", e);
                    }

                    resolve(fileWarnings); // Resolve on success, carrying any warnings found
                }
            };

            // No response at all: the connection was dropped, which is how a proxy often refuses a file that is
            // too large (#2838) before the browser has sent all of it
            xhr.onerror = function () {
                console.error("An error occurred during the request:", xhr.status, xhr.statusText);
                showFileError(cfg.text.uploadInterrupted);
                reject(new Error("An error occurred during the request: " + xhr.status + " " + xhr.statusText));
            };

            xhr.onabort = function () {
                reject(new Error("Upload cancelled"));
            };

            // all of the file is on the server, which now processes it: aborting can't stop that any more
            xhr.upload.onload = function () {
                xhr.iptSent = true;
                // an open "Stop the upload?" question becomes the processing note once nothing is left to stop
                if ($("#upload-stop-prompt").is(":visible")) {
                    askToStopUploads();
                }
            };

            xhr.upload.onprogress = function (event) {
                if (event.lengthComputable) {
                    var percent = Math.round((event.loaded / event.total) * 100);
                    progressBar.style.width = percent + "%";
                    fileStatus.innerText =
                        percent +
                        "% (" +
                        formatFileSize(event.loaded) +
                        " / " +
                        formatFileSize(event.total) +
                        ")";

                    if (percent === 100) {
                        fileStatus.innerText = cfg.text.processingFile;
                        progressBar.classList.add("progressBar-loader");
                    } else {
                        progressBar.classList.remove("progressBar-loader");
                    }
                }
            };

            xhr.onloadend = function () {
                progressBar.style.width = "100%"; // Set progress to 100%

                // Hide progress bar
                var fileProgressBarWrapper = document.querySelector('.fileItem[data-file-index="' + fileIndex + '"] .progressBar');
                if (fileProgressBarWrapper) {
                    fileProgressBarWrapper.classList.add("d-none");
                }

                // Display done icon, unless the upload failed (the warning icon is shown instead)
                if (!failed) {
                    fileDoneIcon.style.visibility = "visible";
                }

                // "Upload Complete", set to empty
                fileStatus.innerText = "";

                resolve(); // Resolve the promise once the request has completed
            };

            xhr.send(formData);
        });
    }

    function formatFileSize(bytes) {
        if (bytes === 0) return "0 Bytes";
        var k = 1000;
        var sizes = ["Bytes", "KB", "MB", "GB", "TB"];
        var i = Math.floor(Math.log(bytes) / Math.log(k));
        var parsed = parseFloat((bytes / Math.pow(k, i)).toFixed(1));
        var locale = cfg.locale;
        var formatted;

        try {
            formatted = parsed.toLocaleString(locale.replace("_", "-"), { minimumFractionDigits: 1, maximumFractionDigits: 1 });
        } catch (e) {
            formatted = parsed.toLocaleString("en", { minimumFractionDigits: 1, maximumFractionDigits: 1 });
        }

        return formatted + " " + sizes[i];
    }

    function closeModal() {
        // Get the modal element
        var modal = document.getElementById("source-data-modal");

        // Add the "hide" class to hide the modal
        modal.classList.add("hide");

        // Remove the "show" class to ensure the modal is no longer displayed
        modal.classList.remove("show");

        // Reset the inline style to hide the modal
        modal.style.display = "none";

        // Remove the modal from the DOM to clean up
        modal.parentNode.removeChild(modal);
    }

    // Spy confirm overwrite warnings and enable/disable submit button
    const fileListDiv = document.getElementById('fileList');

    if (fileListDiv) {
        const observer = new MutationObserver(function () {
            var fileErrors = $(".fileError");
            var fileOutOfSpaceCallout = $("#callout-not-enough-space");
            var fileItems = $(".fileItem");

            if (totalFreeSpace - totalFilesSize < 0) {
                fileOutOfSpaceCallout.show();
            } else {
                fileOutOfSpaceCallout.hide();
            }

            var outOfSpaceDisplayed = fileOutOfSpaceCallout.css("display") !== "none";

            if (fileErrors.length > 0 || outOfSpaceDisplayed) {
                sendButton.hide();
            } else if (!sendButton.hasClass("clicked")) {
                sendButton.show();
            }

            if (fileItems.length === 0) {
                sendButton.hide();
            }
        });

        const config = {attributes: true, childList: true, subtree: true};

        observer.observe(fileListDiv, config);

        // remove error classes/icons if confirmed
        $('#fileList').on('click', '.confirmOverwriteSourceFileLink', function () {
            var fileIndex = $(this).data('index');

            var fileItemElement = $('.fileItem[data-file-index="' + fileIndex + '"]');
            fileItemElement.find('.fileError').remove();

            var fileNameWithExtension = fileItemElement.find('.fileName').text();
            var fileNameWithoutExtension = fileNameWithExtension.substring(0, fileNameWithExtension.lastIndexOf('.')).replace(/\s/g, "");

            confirmedFiles.push(fileNameWithoutExtension);

            var fileWarningIconElement = fileItemElement.find('.fileWarningIcon');
            var fileDoneIconElement = fileItemElement.find('.fileDoneIcon');

            fileWarningIconElement.css({
                'display': 'none',
                'visibility': 'hidden'
            });

            fileDoneIconElement.css({'display': 'block'});

            // Prevent the default link behavior
            return false;
        });
    }

    // the two dropdowns of the "Add mapping" dialog
    $("#add-mapping-source, #rowType").select2({
        placeholder: '',
        dropdownParent: $('#mapping-modal'),
        language: {
            noResults: function () {
                return cfg.text.noResults;
            }
        },
        width: "100%",
        minimumResultsForSearch: 15,
        theme: 'bootstrap4'
    });
    $("#manager").select2({
        placeholder: cfg.text.managersSelect,
        dropdownParent: $('#managers-modal'),
        language: {
            noResults: function () {
                return cfg.text.noResults;
            }
        },
        width: "100%",
        minimumResultsForSearch: 15,
        theme: 'bootstrap4'
    });
    $("#network").select2({
        placeholder: cfg.text.networksSelect,
        dropdownParent: $('#networks-modal'),
        language: {
            noResults: function () {
                return cfg.text.noResults;
            }
        },
        width: "100%",
        minimumResultsForSearch: 15,
        theme: 'bootstrap4'
    });


    $(".proxy-button-delete-from-ipt").on('click', function () {
        $(".confirmDeletionFromIptOnly").click();
    });

    $(".proxy-button-view-resource").on('click', function () {
        $("#top-button-view-resource")[0].click();
    });

    $(".proxy-button-undelete-resource").on('click', function () {
        $(".confirmUndeletion").click();
    });

    $(".button-show-delete-resource-modal").on('click', function () {
        var dialogWindow = $("#delete-resource-modal");
        dialogWindow.modal('show');
    });

    $(".button-show-delete-resource-disabled-modal").on('click', function () {
        var dialogWindow = $("#delete-resource-disabled-modal");
        dialogWindow.modal('show');
    });


    // the resource bar replaces the heading as soon as its actions reach the navbar (which shrinks on scroll), so it is
    // there when "On this page" jumps to the first section, which leaves room for it
    var resourceNav = document.getElementById("resource-nav");
    var mainNav = document.querySelector(".main-nav");
    var headActions = document.querySelector(".ov-head .ov-acts");
    function displayHideSecondNavOnScroll() {
        var navBottom = mainNav.getBoundingClientRect().bottom;
        resourceNav.style.top = navBottom + "px";
        resourceNav.hidden = headActions.getBoundingClientRect().top > navBottom;
    }
    window.addEventListener("scroll", displayHideSecondNavOnScroll, {passive: true});
    window.addEventListener("resize", displayHideSecondNavOnScroll);
    displayHideSecondNavOnScroll();

    $(".proxy-button-publish").on('click', function () {
        var target = document.querySelector(".ov-head #publishButton, .ov-head #publish-button-blocked");
        if (target) target.click();
    });

    $("#view-metadata-button").on('click', function () {
        var dialogWindow = $("#datapackage-metadata-modal");
        dialogWindow.modal('show');
    });

    $('.show-metadata-validation-result').on('click', function (e) {
        e.preventDefault();
        var dialogWindow = $("#metadata-validation-result-modal");
        dialogWindow.modal('show');
    });

    // ---- card headings: actions that don't fit beside the title go into the card's "..." menu ----
    // the links, buttons and forms themselves move, so their handlers and ids stay
    function initCardActions(head) {
        var menu = head.querySelector(':scope > .ov-card-menu');
        var title = head.querySelector(':scope > h2');
        if (!menu || !title) return null;
        var list = menu.querySelector('.dropdown-menu');
        var toggle = menu.querySelector('.ov-more-btn');
        var actions = [].filter.call(head.children, function (el) {
            return el.matches('.ov-hact') || el.matches('form') && el.querySelector('.ov-hact');
        });
        if (!actions.length) return null;

        function button(el) {
            return el.matches('form') ? el.querySelector('button') : el;
        }

        function unfold() {
            if (!head.classList.contains('ov-folded-acts')) return;
            bootstrap.Dropdown.getOrCreateInstance(toggle).hide();
            actions.forEach(function (el) {
                button(el).classList.replace('dropdown-item', 'ov-hact');
                head.insertBefore(el, menu);
            });
            list.querySelectorAll(':scope > .ov-fold-item').forEach(function (li) { li.remove(); });
            head.classList.remove('ov-folded-acts');
        }

        function fold() {
            var first = list.firstElementChild;
            actions.forEach(function (el) {
                var li = document.createElement('li');
                li.className = 'ov-fold-item';
                button(el).classList.replace('ov-hact', 'dropdown-item');
                li.appendChild(el);
                list.insertBefore(li, first);
            });
            // deleting stays apart from the rest
            if (first && first.querySelector('.dropdown-item-danger')) {
                var divider = document.createElement('li');
                divider.className = 'ov-fold-item';
                divider.innerHTML = '<hr class="dropdown-divider">';
                list.insertBefore(divider, first);
            }
            head.classList.add('ov-folded-acts');
        }

        // they fit when all of them are on the title's line
        function fits() {
            function middle(el) {
                var box = el.getBoundingClientRect();
                return box.top + box.height / 2;
            }
            var line = middle(title);
            return actions.map(button).concat(toggle).every(function (el) {
                return !el.getClientRects().length || Math.abs(middle(el) - line) < 8;
            });
        }

        return function () {
            unfold();
            if (!fits()) fold();
        };
    }

    (function () {
        var updates = [].map.call(document.querySelectorAll('#sections .ov-card .ov-ch'), initCardActions).filter(Boolean);
        var width = window.innerWidth;

        function updateAll() {
            updates.forEach(function (update) { update(); });
        }

        updateAll();
        // the text is wider or narrower once the fonts are there
        if (document.fonts && document.fonts.ready) document.fonts.ready.then(updateAll);
        // the width only: on phones the height changes with the address bar
        $(window).on('resize', function () {
            if (window.innerWidth === width) return;
            width = window.innerWidth;
            updateAll();
        });
    })();

    // ---- redesigned overview: actions that hand over to the existing buttons and modals ----
    // when registering is blocked, the greyed-out Register link opens the list of what's missing
    $('#register-blocked').on('click', function () {
        var checks = document.getElementById('registration-checks');
        checks.open = true;
        checks.scrollIntoView({behavior: 'smooth', block: 'center'});
    });
    // when publishing is blocked the header button points at the reasons in the banner
    $('#publish-button-blocked, .ov-see-blockers').on('click', function (e) {
        e.preventDefault();
        document.getElementById('overview-status').scrollIntoView({behavior: 'smooth', block: 'center'});
    });
    $('.ov-open-add-source').on('click', function (e) {
        e.preventDefault();
        $('#add-source-button').trigger('click');
    });
    $('.ov-show-report').on('click', function () {
        if (!$('#dwcaReport').is(':visible')) {
            setReportVisible(true);
        }
    });

    // ---- sources and mappings: filter and search; sections (core, extensions; events, entities, ...) fold to a
    // heading listing their mappings, and searching or filtering opens them; many unused sources folded into one
    // line ----
    (function () {
        var $data = $('#ov-data');
        if (!$data.length) return;

        var state = {filter: 'all', query: '', unusedOpen: false};

        function matches($row) {
            if (state.query && String($row.attr('data-ov-text') || '').indexOf(state.query) === -1) return false;
            if (state.filter === 'changed') return $row.attr('data-ov-changed') === 'true' || $row.attr('data-ov-mapping-changed') === 'true';
            if (state.filter === 'unmapped') return $row.attr('data-ov-unmapped') === 'true';
            if (state.filter === 'problems') return $row.attr('data-ov-problem') === 'true';
            return true;
        }
        function isVisible() { return !$(this).hasClass('ov-filtered') && !$(this).hasClass('ov-hidden'); }

        function render() {
            var narrowing = state.filter !== 'all' || state.query !== '';
            $('[data-ov-filter]').each(function () {
                this.setAttribute('aria-pressed', $(this).attr('data-ov-filter') === state.filter);
            });

            var $rows = $data.find('tr.ov-row');
            var $unused = $data.find('.ov-unused-row');
            var total = 0;
            $rows.each(function () {
                var ok = matches($(this));
                $(this).toggleClass('ov-filtered', !ok);
                if (ok) total++;
            });

            // a section shows its rows when opened, or while searching or filtering; its heading shows while a
            // row under it matches
            $data.find('tr.ov-sec').each(function () {
                var $sec = $(this);
                var $secRows = $rows.filter('[data-ov-sec="' + $sec.attr('data-ov-sec') + '"]');
                var open = narrowing || !$sec.hasClass('ov-closed');
                $secRows.toggleClass('ov-hidden', !open);
                $sec.toggleClass('ov-shown', open).toggle($secRows.not('.ov-filtered').length > 0);
                $sec.find('.ov-sec-toggle').attr('aria-expanded', open);
            });

            $unused.each(function () { $(this).toggleClass('ov-filtered', !matches($(this))); });
            var unusedMatching = $unused.not('.ov-filtered').length;
            var $fold = $data.find('.ov-unused[data-ov-foldable]');
            $fold.toggleClass('ov-folded', !narrowing && !state.unusedOpen);
            $fold.find('.ov-unused-toggle').toggle(!narrowing).each(function () {
                $(this).text(state.unusedOpen ? $(this).attr('data-hide') : $(this).attr('data-show'));
            });

            // column names only above open rows; the table and the unused list only when something in them matches
            $data.find('table.ov-table thead').toggle($rows.filter(isVisible).length > 0);
            $data.find('table.ov-table').toggle(total > 0);
            $data.find('.ov-unused').toggle(unusedMatching > 0);
            $data.find('.ov-nomatch').toggle(($rows.length + $unused.length) > 0 && total + unusedMatching === 0);
        }

        // the whole heading folds and opens its section, except the links to the mappings in it
        $data.on('click', 'tr.ov-sec', function (e) {
            if ($(e.target).closest('a').length) return;
            $(this).toggleClass('ov-closed', $(this).hasClass('ov-shown'));
            render();
        });
        $data.on('click', '.ov-unused-toggle', function () {
            state.unusedOpen = !state.unusedOpen;
            render();
        });
        $('[data-ov-filter]').on('click', function () {
            state.filter = $(this).attr('data-ov-filter');
            render();
        });
        $('#ov-data-filter').on('input', function () {
            state.query = $(this).val().trim().toLowerCase();
            render();
        });
        render();
    })();
});
