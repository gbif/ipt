/**
 * Generic scroll-spy: highlights a table-of-contents link (adds an "active"
 * class) for whichever content section currently sits just below a sticky
 * navbar, using IntersectionObserver — no cached offsets, so it stays
 * correct even when content above a section changes height after load
 * (tables populating, async content rendering, images/fonts loading, etc).
 *
 * Convention: each TOC link's href points to a small anchor element
 * (e.g. <span id="anchor-foo">); the actual section that gets activated
 * and scrolled to is the element with id="foo" (the "anchor-" prefix
 * stripped). This lets the anchor sit anywhere convenient while the
 * "section" used for activation/scrolling can be a different element.
 *
 * Usage:
 *   var spy = IptScrollSpy.init({
 *     tocSelector: '.bd-toc nav a',       // required: TOC links
 *     navbarHeightVar: '--navbar-height', // optional: CSS custom property (px), default shown
 *     activeClass: 'active',              // optional
 *     stickySelector: '.mp-toolbar',      // optional: a sticky bar under the navbar; while stuck, sections
 *                                         // count as current once they pass its bottom edge
 *     onActivate: function ($link) {}     // optional: called whenever the active link changes
 *   });
 *
 *   // later, if content is swapped in/out dynamically:
 *   spy.refresh();
 *   // when the page/section is torn down:
 *   spy.destroy();
 *
 * Returns null if tocSelector matches no links, or none of them resolve
 * to a real section element.
 */
(function (window, $) {
    'use strict';

    function createScrollSpy(options) {
        var settings = $.extend({
            tocSelector: '.bd-toc nav a',
            navbarHeightVar: '--navbar-height',
            activeClass: 'active',
            stickySelector: null,
            onActivate: null
        }, options);

        var $tocLinks = $(settings.tocSelector);
        if (!$tocLinks.length) return null;

        function getNavbarOffset() {
            var value = getComputedStyle(document.documentElement)
                .getPropertyValue(settings.navbarHeightVar);
            return parseInt(value, 10) || 0;
        }

        function resolveSection($link) {
            var anchor = $($link.attr('href'));
            if (!anchor.length) return null;
            var sectionId = anchor[0].id.replace('anchor-', '');
            var $section = $('#' + sectionId);
            return $section.length ? $section[0] : null;
        }

        var sectionToLink = new Map();
        $tocLinks.each(function () {
            var $link = $(this);
            var el = resolveSection($link);
            if (el) sectionToLink.set(el, $link);
        });

        if (!sectionToLink.size) return null;

        var visibleSections = new Set();
        var observer = null;
        // a link the user clicked stays active until they scroll themselves: sections near the end of the page
        // can't scroll up to the activation line, so the observer alone would never pick them
        var pinnedLink = null;

        // the shown section latest in document order that starts at or above the line
        function lastSectionAbove(line) {
            var found = null;
            sectionToLink.forEach(function (_link, el) {
                if (el.offsetParent === null || el.getBoundingClientRect().top > line + 1) return;
                if (!found || (found.compareDocumentPosition(el) & Node.DOCUMENT_POSITION_FOLLOWING)) found = el;
            });
            return found;
        }

        // the shown section earliest in document order
        function firstShownSection() {
            var found = null;
            sectionToLink.forEach(function (_link, el) {
                if (el.offsetParent === null) return;
                if (!found || (el.compareDocumentPosition(found) & Node.DOCUMENT_POSITION_FOLLOWING)) found = el;
            });
            return found;
        }

        // under the navbar, or under the sticky bar while it's stuck there
        function getActivationLine() {
            var line = getNavbarOffset();
            var bar = settings.stickySelector ? document.querySelector(settings.stickySelector) : null;
            if (bar && bar.offsetParent !== null) {
                var rect = bar.getBoundingClientRect();
                var stuckAt = parseFloat(getComputedStyle(bar).top) || 0;
                if (rect.top <= stuckAt + 1) line = Math.max(line, rect.bottom);
            }
            return line;
        }

        function isAtBottom() {
            return window.innerHeight + window.scrollY >= document.documentElement.scrollHeight - 2;
        }

        function setActiveLink() {
            if (pinnedLink || isAtBottom()) {
                var $active = pinnedLink;
                if (!$active) {
                    // at the bottom of the page: the last section that's on screen
                    sectionToLink.forEach(function ($link, el) {
                        if (el.offsetParent !== null && el.getBoundingClientRect().top < window.innerHeight) $active = $link;
                    });
                }
                if ($active) {
                    $tocLinks.removeClass(settings.activeClass);
                    $active.addClass(settings.activeClass);
                    if (typeof settings.onActivate === 'function') settings.onActivate($active);
                    return;
                }
            }

            var current = null;
            if (settings.stickySelector) {
                // a sticky bar under the navbar (the mapping pages' toolbar) covers what's just under it: the
                // current section is the last one that starts above the bar's bottom while it's stuck. The line
                // moves, so it's measured here rather than by the observer
                current = lastSectionAbove(getActivationLine());
                // above the first section (the top of the page): that section, the first thing on screen
                if (!current) current = firstShownSection();
            } else {
                // Prefer the section that appears latest in document order among
                // those currently crossing the activation line — that's the one
                // the user has most recently scrolled into.
                sectionToLink.forEach(function (_link, el) {
                    if (!visibleSections.has(el)) return;
                    if (!current || (current.compareDocumentPosition(el) & Node.DOCUMENT_POSITION_FOLLOWING)) {
                        current = el;
                    }
                });
                // the line is in the gap between two sections (their margins): the last one that started above it
                if (!current) current = lastSectionAbove(getNavbarOffset());
            }

            $tocLinks.removeClass(settings.activeClass);
            if (current) {
                sectionToLink.get(current).addClass(settings.activeClass);
            }

            if (typeof settings.onActivate === 'function') {
                settings.onActivate(current ? sectionToLink.get(current) : null);
            }
        }

        function initObserver() {
            if (observer) observer.disconnect();
            visibleSections.clear();

            var navbarHeight = getNavbarOffset();
            // Collapse the observation area to a thin horizontal line just
            // below the sticky navbar. Whichever section crosses that line
            // is "current" — reflects what's actually on screen right now.
            var bottomMargin = Math.max(window.innerHeight - navbarHeight - 1, 0);

            observer = new IntersectionObserver(function (entries) {
                entries.forEach(function (entry) {
                    if (entry.isIntersecting) {
                        visibleSections.add(entry.target);
                    } else {
                        visibleSections.delete(entry.target);
                    }
                });
                setActiveLink();
            }, {
                root: null,
                rootMargin: '-' + navbarHeight + 'px 0px -' + bottomMargin + 'px 0px',
                threshold: 0
            });

            sectionToLink.forEach(function (_link, el) {
                observer.observe(el);
            });
        }

        function scrollToTarget(e) {
            var $link = $(this);
            var el = resolveSection($link);
            if (!el) return;

            e.preventDefault();
            pinnedLink = $link;
            setActiveLink();
            el.scrollIntoView({ behavior: 'smooth' });
            history.pushState(null, '', $link.attr('href'));
        }

        initObserver();

        var resizeTimer = null;
        function onResize() {
            clearTimeout(resizeTimer);
            resizeTimer = setTimeout(initObserver, 150);
        }

        function unpin() {
            pinnedLink = null;
        }

        $(window).on('resize', onResize);
        $(window).on('scroll', setActiveLink);
        $(window).on('wheel touchstart keydown', unpin);
        $tocLinks.on('click', scrollToTarget);

        return {
            refresh: initObserver,
            destroy: function () {
                if (observer) observer.disconnect();
                $(window).off('resize', onResize);
                $(window).off('scroll', setActiveLink);
                $(window).off('wheel touchstart keydown', unpin);
                $tocLinks.off('click', scrollToTarget);
            }
        };
    }

    window.IptScrollSpy = {
        init: createScrollSpy
    };
})(window, jQuery);