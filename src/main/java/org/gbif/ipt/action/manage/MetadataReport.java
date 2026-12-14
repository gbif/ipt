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
package org.gbif.ipt.action.manage;

import org.gbif.ipt.config.Constants;
import org.gbif.ipt.validation.ActionValidationResult;
import org.gbif.ipt.validation.ActionValidationResult.FieldError;
import org.gbif.metadata.eml.ipt.model.Agent;
import org.gbif.metadata.eml.ipt.model.Eml;
import org.gbif.metadata.eml.ipt.model.KeywordSet;
import org.gbif.metadata.eml.ipt.model.Party;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import javax.annotation.Nullable;

import org.apache.commons.lang3.StringUtils;

import lombok.Value;

/**
 * The metadata validation report on the overview: per metadata section, the problems of the section itself, then
 * the problems of each item (an area, a person), named the way the metadata editor names it.
 * <ul>
 *   <li>A message is listed once per item. A rule about several fields of one thing (a last name, an organization or
 *   a position) is on each field; the same message about different things in an item (two related project
 *   personnel without a last name) is counted.</li>
 *   <li>A section error that only repeats what one of its items says isn't listed again.</li>
 * </ul>
 */
public final class MetadataReport {

  /** The keyword sets the IPT adds from the dataset type; the editor doesn't show or number them. */
  private static final Set<String> AUTO_THESAURI = Stream.of(
          Constants.THESAURUS_DATASET_TYPE, Constants.THESAURUS_DATASET_SUBTYPE)
      .map(String::toLowerCase)
      .collect(Collectors.toSet());

  /** A message, and how many things it is about (shown when more than one). */
  @Value
  public static class Problem {
    String message;
    int count;
  }

  /**
   * An item with problems. People are named ({@link #name}); other items by a text key and their number as the
   * editor shows it ("Area {0}").
   */
  @Value
  public static class Item {
    @Nullable String name;
    @Nullable String key;
    int number;
    List<Problem> problems;
  }

  @Value
  public static class Section {
    /** The {@link org.gbif.ipt.model.voc.MetadataSection} name. */
    String section;
    List<Problem> problems;
    List<Item> items;
  }

  private MetadataReport() {
  }

  /** The sections with problems, in the order of the collector. */
  public static List<Section> of(Map<String, ActionValidationResult> results, @Nullable Eml eml) {
    List<Section> sections = new ArrayList<>();
    for (Map.Entry<String, ActionValidationResult> e : results.entrySet()) {
      if (e.getValue().hasErrors()) {
        sections.add(section(e.getKey(), e.getValue(), eml));
      }
    }
    return sections;
  }

  private static Section section(String name, ActionValidationResult result, @Nullable Eml eml) {
    // per item (null: the section itself), per message, the things it is about
    Map<String, Map<String, Set<String>>> byItem = new LinkedHashMap<>();
    Map<String, FieldError> firstOfItem = new LinkedHashMap<>();
    for (FieldError fe : result.getFieldErrors()) {
      String itemId = fe.getItemKey() == null ? "" : fe.getItemKey() + "#" + fe.getItemNumber();
      firstOfItem.putIfAbsent(itemId, fe);
      byItem.computeIfAbsent(itemId, k -> new LinkedHashMap<>())
          .computeIfAbsent(fe.getMessage(), k -> new LinkedHashSet<>())
          .add(thing(fe.getField()));
    }

    Set<String> itemMessages = new LinkedHashSet<>();
    byItem.values().forEach(m -> itemMessages.addAll(m.keySet()));

    List<Problem> own = new ArrayList<>(problems(byItem.getOrDefault("", Collections.emptyMap())));
    for (String ae : result.getActionErrors()) {
      if (!itemMessages.contains(ae) && own.stream().noneMatch(p -> p.getMessage().equals(ae))) {
        own.add(new Problem(ae, 1));
      }
    }

    List<Item> items = new ArrayList<>();
    for (Map.Entry<String, Map<String, Set<String>>> e : byItem.entrySet()) {
      if (!e.getKey().isEmpty()) {
        FieldError fe = firstOfItem.get(e.getKey());
        items.add(item(fe, problems(e.getValue()), eml));
      }
    }
    return new Section(name, own, items);
  }

  private static List<Problem> problems(Map<String, Set<String>> byMessage) {
    return byMessage.entrySet().stream()
        .map(e -> new Problem(e.getKey(), e.getValue().size()))
        .collect(Collectors.toList());
  }

  /**
   * What a field belongs to: its path without the last part (eml.project.personnel[1].lastName ->
   * eml.project.personnel[1]), so the fields of one person count once.
   */
  private static String thing(@Nullable String field) {
    if (field == null) {
      return "";
    }
    int dot = field.lastIndexOf('.');
    return dot < 0 ? field : field.substring(0, dot);
  }

  private static Item item(FieldError fe, List<Problem> problems, @Nullable Eml eml) {
    int index = fe.getItemNumber() - 1;
    if (eml != null && fe.getField().startsWith("eml.parties[") && index < eml.getParties().size()) {
      Party party = eml.getParties().get(index);
      String name = party == null ? null : displayName(party.getAgent());
      if (name != null) {
        return new Item(name, null, 0, problems);
      }
    }
    if (eml != null && fe.getField().startsWith("eml.keywords[") && index < eml.getKeywords().size()) {
      return new Item(null, fe.getItemKey(), visibleKeywordSetNumber(eml.getKeywords(), index), problems);
    }
    return new Item(null, fe.getItemKey(), fe.getItemNumber(), problems);
  }

  /**
   * A person's name as on their card in the contacts editor (contacts.js displayName): salutation, first and last
   * name, else the organization, else the first position.
   */
  @Nullable
  static String displayName(@Nullable Agent agent) {
    if (agent == null) {
      return null;
    }
    String name = Stream.of(agent.getSalutation(), agent.getFirstName(), agent.getLastName())
        .map(StringUtils::trimToNull)
        .filter(Objects::nonNull)
        .collect(Collectors.joining(" "));
    if (name.isEmpty()) {
      name = StringUtils.trimToEmpty(agent.getOrganisation());
    }
    if (name.isEmpty() && agent.getPosition() != null) {
      name = agent.getPosition().stream()
          .map(StringUtils::trimToNull)
          .filter(Objects::nonNull)
          .findFirst()
          .orElse("");
    }
    return name.isEmpty() ? null : name;
  }

  /** The number of a keyword set among the ones the editor shows (it hides the dataset type sets), from 1. */
  static int visibleKeywordSetNumber(List<KeywordSet> sets, int index) {
    int number = 0;
    for (int i = 0; i <= index && i < sets.size(); i++) {
      KeywordSet set = sets.get(i);
      String thesaurus = set == null ? "" : StringUtils.defaultString(set.getKeywordThesaurus()).toLowerCase();
      if (!AUTO_THESAURI.contains(thesaurus)) {
        number++;
      }
    }
    return Math.max(number, 1);
  }
}
