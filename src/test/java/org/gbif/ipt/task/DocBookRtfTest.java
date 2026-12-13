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

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import com.lowagie.text.Anchor;
import com.lowagie.text.Chunk;
import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.List;
import com.lowagie.text.ListItem;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.rtf.RtfWriter2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class DocBookRtfTest {

  private final Font font = FontFactory.getFont(FontFactory.TIMES_ROMAN, 12, Font.NORMAL, Color.BLACK);
  private final Font fontBold = FontFactory.getFont(FontFactory.TIMES_BOLD, 12, Font.BOLD, Color.BLACK);
  private final Font fontLink = FontFactory.getFont(FontFactory.TIMES_ROMAN, 12, Font.UNDERLINE, Color.BLUE);
  private final DocBookRtf docBook = new DocBookRtf(font, fontBold, fontLink);

  /**
   * The value as text: *bold*, ^superscript, _subscript, [link](url), "- " and "1. " for list items (indented by
   * nesting), new lines for line breaks.
   */
  private String text(String value) {
    Paragraph p = new Paragraph();
    docBook.append(p, value);
    StringBuilder out = new StringBuilder();
    write(out, p, "");
    return out.toString();
  }

  private void write(StringBuilder out, Element element, String indent) {
    if (element instanceof ListItem item) {
      for (Element part : item) {
        write(out, part, indent);
      }
    } else if (element instanceof List list) {
      int number = 1;
      for (Element item : list.getItems()) {
        if (item instanceof List nested) {
          write(out, nested, indent + "  ");
        } else {
          out.append(indent).append(list.isNumbered() ? number++ + ". " : "- ");
          write(out, item, indent);
          out.append('\n');
        }
      }
    } else if (element instanceof Anchor anchor) {
      out.append('[').append(anchor.getContent()).append("](").append(anchor.getReference()).append(')');
    } else if (element instanceof Phrase phrase) {
      for (Element part : phrase) {
        write(out, part, indent);
      }
    } else if (element instanceof Chunk chunk) {
      String content = chunk.getContent();
      Float rise = chunk.getChunkAttributes() == null ? null : (Float) chunk.getChunkAttributes().get(Chunk.SUBSUPSCRIPT);
      if (rise != null && rise > 0) {
        out.append('^').append(content);
      } else if (rise != null && rise < 0) {
        out.append('_').append(content);
      } else if (chunk.getFont() == fontBold) {
        out.append('*').append(content).append('*');
      } else {
        out.append(content);
      }
    }
  }

  private String rtf(String value) throws Exception {
    Document doc = new Document();
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    RtfWriter2.getInstance(doc, out);
    doc.open();
    Paragraph p = new Paragraph();
    docBook.append(p, value);
    doc.add(p);
    doc.close();
    return out.toString(StandardCharsets.ISO_8859_1);
  }

  @Test
  public void paragraphsAndInlineFormatting() {
    assertEquals("First *bold* with H_2O and m^2 and [GBIF](https://www.gbif.org).\n\nSecond.\n",
      text("<para>First <emphasis>bold</emphasis> with H<subscript>2</subscript>O and m<superscript>2</superscript>"
        + " and <ulink url=\"https://www.gbif.org\"><citetitle>GBIF</citetitle></ulink>.</para><para>Second.</para>"));
  }

  @Test
  public void whitespaceCollapsedAndTrimmed() {
    assertEquals("Long text over lines, *bold *here.\n\nNext.\n",
      text("\n  <para>\n    Long   text\n    over lines, <emphasis> bold </emphasis> here.\n  </para>\n"
        + "  <para>Next.</para>\n"));
  }

  @Test
  public void sectionsWithTitles() {
    assertEquals("Intro.\n\n*Methods*\n\nWe counted.\n",
      text("<para>Intro.</para><section><title> Methods </title><para>We counted.</para></section>"));
  }

  @Test
  public void emptyBlocksSkipped() {
    assertEquals("Text.\n",
      text("<para> </para><section><title> </title><para>Text.</para></section><para><literalLayout>\n"
        + "</literalLayout></para><para><itemizedlist><listitem><para> </para></listitem></itemizedlist></para>"));
  }

  @Test
  public void lists() {
    assertEquals("Before.\n- One\n- Two\n  1. Nested\n  2. Nested two\n- Three\nAfter.\n",
      text("<para>Before.</para><para><itemizedlist><listitem><para>One</para></listitem>"
        + "<listitem><para>Two</para><para><orderedlist><listitem><para>Nested</para></listitem>"
        + "<listitem><para>Nested two</para></listitem></orderedlist></para></listitem>"
        + "<listitem><para>Three</para></listitem></itemizedlist></para><para>After.</para>"));
  }

  @Test
  public void listItemWithTwoParagraphs() {
    assertEquals("- First\nSecond\n", text("<para><itemizedlist><listitem><para>First</para><para>Second</para>"
      + "</listitem></itemizedlist></para>"));
  }

  @Test
  public void literalLayoutKeepsLineBreaks() {
    assertEquals("Code:\n\nline 1\n  line 2\n",
      text("<para>Code:</para><para><literalLayout>\nline 1\n  line 2\n</literalLayout></para>"));
  }

  @Test
  public void unsafeLinksKeepTheirText() {
    assertEquals("Click here and [https://www.gbif.org](https://www.gbif.org).\n",
      text("<para><ulink url=\"javascript:alert(1)\"><citetitle>Click here</citetitle></ulink> and "
        + "<ulink url=\"www.gbif.org\"/>.</para>"));
  }

  @Test
  public void escapedDocBook() {
    assertEquals("Escaped *text*\n", text("&lt;para&gt;Escaped &lt;emphasis&gt;text&lt;/emphasis&gt;&lt;/para&gt;"));
  }

  @Test
  public void plainText() {
    assertEquals("Plain text from an old IPT\nwith a < sign and <www.gbif.org> & more\n",
      text(" Plain text from an old IPT\r\nwith a < sign and <www.gbif.org> &amp; more "));
  }

  @Test
  public void legacyHtml() {
    assertEquals("*Bold* and [link](https://gbif.org)\nnext line\n- One\n- Two\nAfter\n",
      text("<p><b>Bold</b> and <a href=\"https://gbif.org\">link</a><br>next line</p><ul><li>One</li><li>Two</li>"
        + "</ul><p>After</p>"));
  }

  @Test
  public void rtfOutput() throws Exception {
    String rtf = rtf("<section><title>Methods</title><para>First <emphasis>bold</emphasis> with "
      + "H<subscript>2</subscript>O and m<superscript>2</superscript> and "
      + "<ulink url=\"https://www.gbif.org\"><citetitle>GBIF</citetitle></ulink>.</para>"
      + "<para><itemizedlist><listitem><para>Bullet {one}</para></listitem></itemizedlist></para>"
      + "<para><literalLayout>a  b</literalLayout></para></section>");

    assertFalse(rtf.contains("<"), "no tags left");
    assertTrue(rtf.contains("\\b"), "emphasis is bold");
    assertTrue(rtf.contains("\\sub 2"));
    assertTrue(rtf.contains("\\super 2"));
    assertTrue(rtf.contains("HYPERLINK https://www.gbif.org"));
    assertTrue(rtf.contains("\\listtext"), "written as a list");
    assertTrue(rtf.contains("\\u8226"), "bullet symbol");
    assertTrue(rtf.contains("Bullet \\{one\\}"), "braces escaped");
    assertTrue(rtf.contains("Courier"), "literal layout in a fixed-width font");
  }
}
