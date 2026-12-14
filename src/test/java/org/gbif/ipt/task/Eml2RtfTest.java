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

import org.gbif.ipt.IptBaseTest;
import org.gbif.ipt.config.AppConfig;
import org.gbif.ipt.mock.MockVocabulariesManager;
import org.gbif.ipt.model.Resource;
import org.gbif.ipt.model.User;
import org.gbif.ipt.service.admin.VocabulariesManager;
import org.gbif.metadata.eml.ipt.EmlFactory;
import org.gbif.metadata.eml.ipt.model.Agent;
import org.gbif.metadata.eml.ipt.model.Eml;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

import javax.xml.parsers.ParserConfigurationException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.xml.sax.SAXException;

import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.PageSize;
import com.lowagie.text.rtf.RtfWriter2;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

public class Eml2RtfTest extends IptBaseTest {

  private AppConfig mockedAppConfig;
  private VocabulariesManager mockedVocabManager;
  private Eml2Rtf eml2Rtf;

  @BeforeEach
  public void setUp() throws ParserConfigurationException, SAXException {
    mockedAppConfig = mock(AppConfig.class);
    mockedVocabManager = new MockVocabulariesManager();
    eml2Rtf = new Eml2Rtf(mockedAppConfig, mockedVocabManager);
  }

  @Test
  public void generateRtfFile() {
    try {
      Document doc = new Document(PageSize.LETTER);
      Resource resource = new Resource();
      Eml eml = EmlFactory.build(Eml2RtfTest.class.getResourceAsStream("/data/eml.xml"));
      resource.setEml(eml);
      resource.setShortname("resource");
      User creator = new User();
      creator.setFirstname("Markus");
      creator.setLastname("Doring");
      resource.setCreator(creator);
      File rtfTempFile = File.createTempFile("resource", ".rtf");
      System.out.println("Writing temporary test RTF file to " + rtfTempFile.getAbsolutePath());
      OutputStream out = new FileOutputStream(rtfTempFile);
      RtfWriter2.getInstance(doc, out);
      eml2Rtf.writeEmlIntoRtf(doc, resource);
      out.close();
      // clean-up tmp file
      rtfTempFile.deleteOnExit();
    } catch (FileNotFoundException e) {
      e.printStackTrace();
    } catch (DocumentException e) {
      e.printStackTrace();
    } catch (IOException e) {
      e.printStackTrace();
    } catch (SAXException e) {
      e.printStackTrace();
    } catch (ParserConfigurationException e) {
      e.printStackTrace();
    }
  }

  @Test
  public void affiliationsAndCorrespondingAuthors() throws Exception {
    Eml eml = new Eml();
    eml.setTitle("Authors");
    Agent first = agent("Ana", "Smith", "Museum", "ana@example.org");
    first.getAddress().addAddress("Main street 1");
    first.getAddress().addAddress(" ");
    first.getAddress().setPostalCode("2100");
    first.getAddress().setCity("Copenhagen");
    Agent second = agent("Joao", "Ferreira", "University", "joao@example.org");
    Agent third = agent("Don", "Johnson", null, null);
    eml.addCreator(first);
    eml.addCreator(second);
    eml.addCreator(third);

    Resource resource = new Resource();
    resource.setEml(eml);
    resource.setShortname("authors");
    User creator = new User();
    creator.setLastname("Doe");
    resource.setCreator(creator);

    Document doc = new Document(PageSize.LETTER);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    RtfWriter2.getInstance(doc, out);
    eml2Rtf.writeEmlIntoRtf(doc, resource);
    // the text: paragraph ends as new lines, without other RTF control words and groups
    String rtf = out.toString(StandardCharsets.ISO_8859_1)
      .replaceAll("\\\\par(?![a-z])", "\n")
      .replaceAll("\\\\[a-z]+-?\\d* ?", "")
      .replaceAll("[{}]", "");

    assertTrue(rtf.contains("Ana Smith1, Joao Ferreira2, Don Johnson\n"), "no number without an affiliation");
    assertTrue(rtf.contains("1 Museum, Main street 1, 2100, Copenhagen; 2 University\n"), "affiliations");
    assertFalse(rtf.contains("["), "no list brackets");
    assertTrue(rtf.contains("Ana Smith (ana@example.org), Joao Ferreira (joao@example.org), Don Johnson"),
      "corresponding authors separated by commas");
  }

  private Agent agent(String firstName, String lastName, String organisation, String email) {
    Agent agent = new Agent();
    agent.setFirstName(firstName);
    agent.setLastName(lastName);
    agent.setOrganisation(organisation);
    if (email != null) {
      agent.addEmail(email);
    }
    return agent;
  }
}
