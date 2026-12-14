/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.gbif.ipt.task;

import java.util.ArrayList;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.jsoup.parser.Parser;

import com.lowagie.text.Anchor;
import com.lowagie.text.Chunk;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.List;
import com.lowagie.text.ListItem;
import com.lowagie.text.Phrase;

/**
 * Writes the DocBook of an EML text field (description, purpose, ...) into an RTF paragraph as formatted text:
 * paragraphs, section titles, lists, emphasis, sub- and superscript, links and literal layout. It reads values the
 * way the metadata editor does: HTML from older IPT versions gets the same formatting, and anything else, such as
 * plain text, is written as it is.
 */
public class DocBookRtf {

  private static final Pattern DOCBOOK_TAG = Pattern.compile(
    "</?(para|section|title|itemizedlist|orderedlist|listitem|emphasis|subscript|superscript|literallayout|ulink"
      + "|citetitle)\\b[^>]*>", Pattern.CASE_INSENSITIVE);
  private static final Pattern HTML_TAG = Pattern.compile(
    "</?(p|div|span|br|ul|ol|li|h[1-6]|pre|code|a|b|strong|em|i|u|sub|sup|table|tr|td)\\b[^>]*>",
    Pattern.CASE_INSENSITIVE);
  // DocBook stored as escaped text, e.g. "&lt;para&gt;..."; the editor reads it the same way
  private static final Pattern DOCBOOK_START =
    Pattern.compile("^<(para|section|title|itemizedlist|orderedlist|literalLayout|emphasis|ulink)\\b",
      Pattern.CASE_INSENSITIVE);
  // the links the editor keeps
  private static final Pattern ALLOWED_URL =
    Pattern.compile("^(https?|ftp)://\\S+$|^mailto:\\S+$", Pattern.CASE_INSENSITIVE);
  private static final Pattern WHITESPACE = Pattern.compile("[ \\t\\r\\n]+");
  private static final Pattern EDGE_LINE_BREAKS = Pattern.compile("^\\n+|\\n+$");
  private static final float LIST_INDENT = 20;
  private static final float SUPERSCRIPT_RISE = 5f;
  private static final float SUBSCRIPT_RISE = -3f;

  private final Font font;
  private final Font fontBold;
  private final Font fontLink;
  // literal layout keeps its columns, as in the editor
  private final Font fontMono;

  public DocBookRtf(Font font, Font fontBold, Font fontLink) {
    this.font = font;
    this.fontBold = fontBold;
    this.fontLink = fontLink;
    this.fontMono = FontFactory.getFont(FontFactory.COURIER, font.getSize() - 1, Font.NORMAL, font.getColor());
  }

  /**
   * Adds the value to the phrase. Text ends with a line break; a list that comes last ends its own paragraph.
   */
  public void append(Phrase target, String value) {
    if (StringUtils.isBlank(value)) {
      return;
    }
    Element root = parse(value, false);
    if (root == null) {
      target.add(new Chunk(Parser.unescapeEntities(value, false).replace("\r\n", "\n").trim(), font));
      target.add(Chunk.NEWLINE);
      return;
    }
    new Blocks(target).addChildren(root);
  }

  /**
   * The value parsed as DocBook or as HTML, or null if it has neither: plain text.
   */
  private static Element parse(String value, boolean unescaped) {
    if (DOCBOOK_TAG.matcher(value).find()) {
      return Jsoup.parse("<root>" + value + "</root>", "", Parser.xmlParser()).selectFirst("root");
    }
    if (HTML_TAG.matcher(value).find()) {
      return Jsoup.parseBodyFragment(value).body();
    }
    if (!unescaped) {
      String text = Parser.unescapeEntities(value, false).trim();
      if (DOCBOOK_START.matcher(text).find()) {
        return parse(text, true);
      }
    }
    return null;
  }

  /**
   * The DocBook name of an element, with HTML names mapped to their DocBook counterpart.
   */
  private static String name(Element element) {
    String name = element.normalName();
    return switch (name) {
      case "p", "div", "tr" -> "para";
      case "ul" -> "itemizedlist";
      case "ol" -> "orderedlist";
      case "li" -> "listitem";
      case "h1", "h2", "h3", "h4", "h5", "h6" -> "title";
      case "pre" -> "literallayout";
      case "b", "strong", "i", "em", "u" -> "emphasis";
      case "sub" -> "subscript";
      case "sup" -> "superscript";
      case "a" -> "ulink";
      default -> name;
    };
  }

  private static boolean isList(String name) {
    return "itemizedlist".equals(name) || "orderedlist".equals(name);
  }

  /**
   * Blocks that a paragraph or list item may hold between its text.
   */
  private static boolean isBlock(String name) {
    return isList(name) || "literallayout".equals(name) || "para".equals(name);
  }

  /**
   * Whether the element holds blocks, e.g. the rows of an HTML table.
   */
  private static boolean hasBlocks(Element element) {
    for (Element descendant : element.getAllElements()) {
      String name = name(descendant);
      if (descendant != element && (isBlock(name) || "title".equals(name) || "section".equals(name))) {
        return true;
      }
    }
    return false;
  }

  /**
   * The text of a literal layout: line breaks kept, line breaks at the start and end dropped; null if blank.
   */
  private static String literalText(Element element) {
    String text = EDGE_LINE_BREAKS.matcher(element.wholeText().replace("\r\n", "\n")).replaceAll("");
    return StringUtils.isBlank(text) ? null : text;
  }

  /**
   * The link target the editor would keep, or null.
   */
  private static String safeUrl(String url) {
    String value = StringUtils.trimToEmpty(url);
    if (StringUtils.startsWithIgnoreCase(value, "www.")) {
      value = "https://" + value;
    }
    return ALLOWED_URL.matcher(value).matches() ? value : null;
  }

  /**
   * Writes block content into one container, separating blocks with an empty line.
   */
  private class Blocks {

    private final Phrase container;
    private final Inline inline = new Inline();
    private boolean hasBlock;
    private boolean afterList;

    Blocks(Phrase container) {
      this.container = container;
    }

    void addChildren(Element parent) {
      for (Node child : parent.childNodes()) {
        addBlock(child);
      }
      flushInline();
    }

    private void addBlock(Node node) {
      if (node instanceof Element element) {
        switch (name(element)) {
          case "section":
            flushInline();
            addChildren(element);
            return;
          case "title":
            flushInline();
            Inline title = new Inline();
            title.addChildren(element, fontBold, 0);
            addText(title);
            return;
          case "para":
            flushInline();
            addPara(element);
            return;
          case "itemizedlist":
          case "orderedlist":
            flushInline();
            List list = list(element);
            if (list != null) {
              // a list is its own paragraph: no empty line before or after it
              container.add(list);
              hasBlock = true;
              afterList = true;
            }
            return;
          case "literallayout":
            flushInline();
            String text = literalText(element);
            if (text != null) {
              startBlock();
              container.add(new Chunk(text, fontMono));
              container.add(Chunk.NEWLINE);
            }
            return;
          default:
            // containers of blocks, e.g. a table of older HTML
            if (hasBlocks(element)) {
              flushInline();
              addChildren(element);
              return;
            }
            break;
        }
      }
      // text and inline elements outside a paragraph
      inline.add(node, font, 0);
    }

    /**
     * A paragraph may hold lists and literal layout between its text.
     */
    private void addPara(Element para) {
      for (Node child : para.childNodes()) {
        if (child instanceof Element element && isBlock(name(element))) {
          addBlock(child);
        } else {
          inline.add(child, font, 0);
        }
      }
      flushInline();
    }

    private void flushInline() {
      addText(inline);
      inline.clear();
    }

    private void addText(Inline text) {
      java.util.List<com.lowagie.text.Element> elements = text.elements();
      if (!elements.isEmpty()) {
        startBlock();
        container.addAll(elements);
        container.add(Chunk.NEWLINE);
      }
    }

    private void startBlock() {
      if (hasBlock && !afterList) {
        container.add(Chunk.NEWLINE);
      }
      hasBlock = true;
      afterList = false;
    }
  }

  /**
   * The list, or null if it has no items.
   */
  private List list(Element element) {
    List list = new List("orderedlist".equals(name(element)), LIST_INDENT);
    // the RTF writer indents nested lists further itself
    list.setIndentationLeft(LIST_INDENT);
    if (!list.isNumbered()) {
      // the default symbol is written as "- ."
      list.setListSymbol(new Chunk("•", font));
    }
    for (Element listItem : element.children()) {
      if (!"listitem".equals(name(listItem))) {
        continue;
      }
      ListItem item = new ListItem("", font);
      ItemBlocks blocks = new ItemBlocks(item);
      blocks.addChildren(listItem);
      blocks.flush();
      if (blocks.hasContent) {
        list.add(item);
      }
      // a nested list follows its item in the list, the way the RTF writer expects it
      for (List nested : blocks.nested) {
        list.add(nested);
      }
    }
    return list.isEmpty() ? null : list;
  }

  /**
   * List items hold their paragraphs on separate lines, without empty lines between them, and end without a line
   * break: the list starts each item on a new line. Nested lists are collected to follow the item, so text after a
   * nested list in the same item comes before it.
   */
  private class ItemBlocks {

    private final ListItem item;
    private final java.util.List<List> nested = new ArrayList<>();
    private final Inline inline = new Inline();
    private boolean hasContent;

    ItemBlocks(ListItem item) {
      this.item = item;
    }

    void addChildren(Element parent) {
      for (Node child : parent.childNodes()) {
        if (child instanceof Element element && "para".equals(name(element))) {
          flush();
          addChildren(element);
          flush();
        } else if (child instanceof Element element && isBlock(name(element))) {
          flush();
          addNested(element);
        } else {
          inline.add(child, font, 0);
        }
      }
    }

    private void addNested(Element element) {
      if (isList(name(element))) {
        List list = list(element);
        if (list != null) {
          nested.add(list);
        }
      } else {
        String text = literalText(element);
        if (text != null) {
          separate();
          item.add(new Chunk(text, fontMono));
        }
      }
    }

    void flush() {
      java.util.List<com.lowagie.text.Element> elements = inline.elements();
      if (!elements.isEmpty()) {
        separate();
        item.addAll(elements);
      }
      inline.clear();
    }

    private void separate() {
      if (hasContent) {
        item.add(Chunk.NEWLINE);
      }
      hasContent = true;
    }
  }

  /**
   * A run of text with its formatting, or a line break.
   */
  private record Run(String text, Font font, float rise, String url, boolean lineBreak) {

    static Run newLine() {
      return new Run("", null, 0, null, true);
    }

    Run withText(String newText) {
      return new Run(newText, font, rise, url, false);
    }
  }

  /**
   * Collects inline content as runs, then writes them with whitespace collapsed across runs and the ends trimmed,
   * as the editor shows them.
   */
  private class Inline {

    private final java.util.List<Run> runs = new ArrayList<>();

    void clear() {
      runs.clear();
    }

    void addChildren(Element parent, Font current, float rise) {
      for (Node child : parent.childNodes()) {
        add(child, current, rise);
      }
    }

    void add(Node node, Font current, float rise) {
      // CDATA sections are text nodes too
      if (node instanceof TextNode text) {
        runs.add(new Run(text.getWholeText(), current, rise, null, false));
        return;
      }
      if (!(node instanceof Element element)) {
        return;
      }
      switch (name(element)) {
        case "emphasis" -> addChildren(element, fontBold, rise);
        case "superscript" -> addChildren(element, current, SUPERSCRIPT_RISE);
        case "subscript" -> addChildren(element, current, SUBSCRIPT_RISE);
        case "br" -> runs.add(Run.newLine());
        // table cells of older HTML: separated by a space, each row is a paragraph
        case "td", "th" -> {
          addChildren(element, current, rise);
          runs.add(new Run(" ", current, rise, null, false));
        }
        case "ulink" -> {
          String url = safeUrl(element.hasAttr("url") ? element.attr("url") : element.attr("href"));
          if (url == null) {
            addChildren(element, current, rise);
          } else {
            String text = element.text();
            runs.add(new Run(StringUtils.isBlank(text) ? url : text, fontLink, rise, url, false));
          }
        }
        // unknown elements, e.g. citetitle: keep their text
        default -> addChildren(element, current, rise);
      }
    }

    java.util.List<com.lowagie.text.Element> elements() {
      java.util.List<Run> normalized = new ArrayList<>();
      boolean previousEndsWithSpace = true; // trims leading whitespace
      for (Run run : runs) {
        if (run.lineBreak()) {
          stripTrailingSpace(normalized);
          normalized.add(run);
          previousEndsWithSpace = true;
          continue;
        }
        String text = WHITESPACE.matcher(run.text()).replaceAll(" ");
        if (previousEndsWithSpace && text.startsWith(" ")) {
          text = text.substring(1);
        }
        if (text.isEmpty()) {
          continue;
        }
        previousEndsWithSpace = text.endsWith(" ");
        normalized.add(run.withText(text));
      }
      // whitespace and line breaks at the end or start would give trailing spaces or empty lines
      while (stripTrailingSpace(normalized) && normalized.get(normalized.size() - 1).lineBreak()) {
        normalized.remove(normalized.size() - 1);
      }
      while (!normalized.isEmpty() && normalized.get(0).lineBreak()) {
        normalized.remove(0);
      }

      java.util.List<com.lowagie.text.Element> elements = new ArrayList<>();
      for (Run run : normalized) {
        if (run.lineBreak()) {
          elements.add(Chunk.NEWLINE);
        } else if (run.url() != null) {
          Anchor anchor = new Anchor(run.text(), run.font());
          anchor.setReference(run.url());
          elements.add(anchor);
        } else {
          Chunk chunk = new Chunk(run.text(), run.font());
          if (run.rise() != 0) {
            chunk.setTextRise(run.rise());
          }
          elements.add(chunk);
        }
      }
      return elements;
    }

    /**
     * Drops whitespace at the end of the runs, up to the last line break.
     *
     * @return whether any runs are left
     */
    private boolean stripTrailingSpace(java.util.List<Run> normalized) {
      while (!normalized.isEmpty()) {
        int last = normalized.size() - 1;
        Run run = normalized.get(last);
        if (run.lineBreak()) {
          return true;
        }
        String text = StringUtils.stripEnd(run.text(), " ");
        if (!text.isEmpty()) {
          normalized.set(last, run.withText(text));
          return true;
        }
        normalized.remove(last);
      }
      return false;
    }
  }
}
