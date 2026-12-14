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

import org.gbif.ipt.model.DataPackageFieldMapping;
import org.gbif.ipt.model.DataPackageMapping;
import org.gbif.ipt.model.DataPackageRowMode;
import org.gbif.ipt.model.DataPackageTableSchema;
import org.gbif.ipt.model.DataPackageTableSchemaForeignKey;
import org.gbif.ipt.model.DataPackageValueKind;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;

/**
 * Makes the rows of a data package mapping's table from one source row: one row, or one per list item, with the
 * generated values ({@link DataPackageValueKind}) filled in. Used when publishing, for the mapping page's preview and
 * by "Split into tables" (DataPackageTablesAction), so all three make the same rows.
 * <p>
 * Keys made from a value are name-based UUIDs (version 5) of the normalized value in a namespace per table, so the same
 * name gives the same key in every publication, and a foreign key made with the same rule matches its primary key.
 */
public class DataPackageRowBuilder {

  public static final String DEFAULT_SEPARATOR = "|";

  // RFC 4122 URL namespace
  private static final UUID URL_NAMESPACE = UUID.fromString("6ba7b811-9dad-11d1-80b4-00c04fd430c8");
  private static final String NAMESPACE_PREFIX = "https://ipt.gbif.org/data-package/";
  private static final Pattern WHITESPACE = Pattern.compile("\\s+");
  // tabs and line breaks: the data package writer drops them
  private static final Pattern WRITE_ESCAPES = Pattern.compile("[\t\n\r]");
  private static final Pattern PLACEHOLDER = Pattern.compile("\\{([^{}]+)}");
  static final String ITEM_PLACEHOLDER = "item";
  static final String POSITION_PLACEHOLDER = "position";

  /**
   * Something that keeps the mapping from making its rows as set up. The key is a text key, the parameters fill it in.
   */
  public record Problem(String key, String... params) {
    @Override
    public String toString() {
      return key + (params.length > 0 ? " " + String.join(", ", params) : "");
    }
  }

  /** a field mapping and the table it belongs to, which names the namespace of the keys it makes */
  private record Rule(DataPackageFieldMapping mapping, String table) {}

  /**
   * @param value the item, normalized
   * @param position its place among the non-empty items of its list, 1 for the first
   * @param list which of the mapping's list columns it comes from (index into the split columns)
   * @param index its place in the list as written, empty items included, for pairing with another list
   */
  private record Item(String value, int position, int list, int index) {}

  private final DataPackageMapping mapping;
  private final String table;
  private final List<DataPackageFieldMapping> usedMappings;
  private final Map<String, Integer> sourceColumnIndexes = new HashMap<>();
  private final Map<String, Rule> links = new HashMap<>();
  private final List<Problem> problems = new ArrayList<>();
  private final Pattern separator;
  private final int mergeColumn;
  private final boolean wholeRowMerge;

  /**
   * @param mapping the mapping whose rows are made
   * @param columns the output columns (field names), in order
   * @param allMappings all data package mappings of the resource, for linked keys
   * @param sourceColumns the source's column names, for templates
   */
  public DataPackageRowBuilder(DataPackageMapping mapping, List<String> columns, List<DataPackageMapping> allMappings,
                               List<String> sourceColumns) {
    this.mapping = mapping;
    this.table = mapping.getDataPackageTableSchemaName() != null ? mapping.getDataPackageTableSchemaName().getName() : "";

    Map<String, DataPackageFieldMapping> byName = new HashMap<>();
    for (DataPackageFieldMapping fm : mapping.getFields()) {
      if (fm.getField() != null && fm.isMapped()) {
        byName.put(fm.getField().getName(), fm);
      }
    }
    this.usedMappings = columns.stream().map(byName::get).toList();

    if (sourceColumns != null) {
      for (int i = 0; i < sourceColumns.size(); i++) {
        sourceColumnIndexes.putIfAbsent(sourceColumns.get(i), i);
      }
    }

    String sep = StringUtils.defaultIfEmpty(mapping.getSeparator(), DEFAULT_SEPARATOR);
    this.separator = Pattern.compile(Pattern.quote(sep));

    DataPackageRowMode mode = mapping.getRowModeOrDefault();
    String mergeKey = mapping.getEffectiveMergeKey();
    this.wholeRowMerge = mapping.isWholeRowMerge();
    this.mergeColumn = mergeKey == null || wholeRowMerge ? -1 : columns.indexOf(mergeKey);
    if (mode == DataPackageRowMode.DISTINCT && mergeKey == null) {
      problems.add(new Problem("manage.mapping.rows.problem.noKey"));
    } else if (mergeKey != null && !wholeRowMerge && mergeColumn < 0) {
      problems.add(new Problem("manage.mapping.rows.problem.keyNotMapped", mergeKey));
    }
    if (mode == DataPackageRowMode.ITEMS && (mapping.getSplitColumns() == null || mapping.getSplitColumns().isEmpty())) {
      problems.add(new Problem("manage.mapping.rows.problem.noLists"));
    }

    for (DataPackageFieldMapping fm : usedMappings) {
      if (fm == null || fm.getValueKind() == null) {
        continue;
      }
      String name = fm.getField().getName();
      switch (fm.getValueKind()) {
        case ITEM, POSITION -> {
          if (mode != DataPackageRowMode.ITEMS) {
            problems.add(new Problem("manage.mapping.rows.problem.itemWithoutList", name));
          }
        }
        case PAIRED -> {
          if (mode != DataPackageRowMode.ITEMS) {
            problems.add(new Problem("manage.mapping.rows.problem.itemWithoutList", name));
          } else if (fm.getPairColumns() == null || fm.getPairColumns().stream().allMatch(Objects::isNull)) {
            problems.add(new Problem("manage.mapping.rows.problem.noPairs", name));
          }
        }
        case ID -> {
          if (fm.getIndex() == null && mode != DataPackageRowMode.ITEMS) {
            problems.add(new Problem("manage.mapping.rows.problem.itemWithoutList", name));
          }
        }
        case LINK -> resolveLink(name, allMappings);
        default -> { }
      }
    }
  }

  /**
   * A linked key takes the rule of the primary key of the table it refers to, from that table's mapping of the same
   * source: a rule reading a column only means something for rows of that source.
   */
  private void resolveLink(String field, List<DataPackageMapping> allMappings) {
    DataPackageTableSchema tableSchema = mapping.getTableSchema();
    String target = null;
    String targetField = null;
    if (tableSchema != null && tableSchema.getForeignKeys() != null) {
      for (DataPackageTableSchemaForeignKey fk : tableSchema.getForeignKeys()) {
        if (fk.getFields() != null && field.equals(fk.getFields().trim()) && fk.getReference() != null) {
          target = StringUtils.defaultIfBlank(fk.getReference().getResource(), table);
          targetField = StringUtils.trimToNull(fk.getReference().getFields());
          break;
        }
      }
    }
    if (target == null || targetField == null) {
      problems.add(new Problem("manage.mapping.rows.problem.notForeignKey", field));
      return;
    }

    String sourceName = mapping.getSource() != null ? mapping.getSource().getName() : null;
    for (DataPackageMapping other : allMappings) {
      if (other.getDataPackageTableSchemaName() == null || !target.equals(other.getDataPackageTableSchemaName().getName())
          || other.getSource() == null || !Objects.equals(sourceName, other.getSource().getName())) {
        continue;
      }
      DataPackageFieldMapping key = other.getField(targetField);
      if (key != null && key.isMapped() && key.getValueKind() != DataPackageValueKind.LINK) {
        links.put(field, new Rule(key, target));
        return;
      }
    }
    problems.add(new Problem("manage.mapping.rows.problem.noLinkedMapping", field, target + "." + targetField,
        StringUtils.defaultString(sourceName)));
  }

  /**
   * @return what keeps the mapping from making its rows as set up, empty if nothing
   */
  public List<Problem> getProblems() {
    return problems;
  }

  /**
   * @return true if rows merge: by a key field, or identical rows
   */
  public boolean isMerging() {
    return wholeRowMerge || mergeColumn >= 0;
  }

  /**
   * @param row a row made by {@link #build}: its values are clean, as written ({@link #clean})
   * @return the value rows merge by: the key field's, or the whole row for identical rows; null if they don't merge or
   * the key field is empty: rows without a key aren't the same row, each stays as it is
   */
  public String mergeKey(String[] row) {
    if (wholeRowMerge) {
      return String.join("\u001F", Arrays.stream(row).map(StringUtils::defaultString).toList());
    }
    return mergeColumn >= 0 ? clean(row[mergeColumn]) : null;
  }

  /**
   * @param in the source row, translations already applied
   * @return the rows it makes: one, one per list item, or none when the list columns are empty
   */
  public List<String[]> build(String[] in) {
    List<String[]> rows = new ArrayList<>();
    if (mapping.getRowModeOrDefault() == DataPackageRowMode.ITEMS) {
      for (Item item : items(in)) {
        rows.add(row(in, item));
      }
    } else {
      rows.add(row(in, null));
    }
    return rows;
  }

  private List<Item> items(String[] in) {
    List<Item> items = new ArrayList<>();
    if (mapping.getSplitColumns() == null) {
      return items;
    }
    List<Integer> lists = mapping.getSplitColumns();
    for (int k = 0; k < lists.size(); k++) {
      Integer column = lists.get(k);
      if (column == null || column < 0 || column >= in.length || in[column] == null) {
        continue;
      }
      int position = 0;
      String[] parts = separator.split(in[column]);
      for (int i = 0; i < parts.length; i++) {
        String value = normalize(parts[i]);
        if (!value.isEmpty()) {
          items.add(new Item(value, ++position, k, i));
        }
      }
    }
    return items;
  }

  private String[] row(String[] in, Item item) {
    String[] out = new String[usedMappings.size()];
    for (int i = 0; i < out.length; i++) {
      DataPackageFieldMapping fm = usedMappings.get(i);
      if (fm != null) {
        // as written: "E1 " is the same key as "E1"
        out[i] = clean(value(new Rule(fm, table), in, item));
      }
    }
    return out;
  }

  private String value(Rule rule, String[] in, Item item) {
    DataPackageFieldMapping fm = rule.mapping();
    if (fm.getValueKind() == null) {
      String value = column(in, fm.getIndex());
      // the constant value where the column is empty or missing
      return StringUtils.isBlank(value) && fm.getDefaultValue() != null ? fm.getDefaultValue() : value;
    }
    return switch (fm.getValueKind()) {
      case ITEM -> item == null ? null : item.value();
      case POSITION -> item == null ? null : String.valueOf(item.position());
      case ID -> {
        String from = fm.getIndex() != null ? column(in, fm.getIndex()) : (item == null ? null : item.value());
        yield StringUtils.isBlank(from) ? null : key(rule.table(), from);
      }
      case TEMPLATE -> template(fm.getTemplate(), in, item);
      case CODE -> {
        // an empty text, or only the template's own characters, is no value: no code
        String text = template(fm.getTemplate(), in, item);
        yield StringUtils.isBlank(text) || !hasValue(fm.getTemplate(), in, item) ? null : key(rule.table(), text);
      }
      case PAIRED -> paired(fm, in, item);
      case LINK -> {
        Rule target = links.get(fm.getField().getName());
        yield target == null ? null : value(target, in, item);
      }
    };
  }

  /**
   * @return the item at the same place, as written, in the list column paired with the item's list; null if none
   */
  private String paired(DataPackageFieldMapping fm, String[] in, Item item) {
    List<Integer> pairs = fm.getPairColumns();
    if (item == null || pairs == null || item.list() >= pairs.size()) {
      return null;
    }
    String list = column(in, pairs.get(item.list()));
    if (list == null) {
      return null;
    }
    String[] parts = separator.split(list);
    String value = item.index() < parts.length ? normalize(parts[item.index()]) : "";
    return value.isEmpty() ? null : value;
  }

  private static String column(String[] in, Integer index) {
    return index != null && index >= 0 && index < in.length ? in[index] : null;
  }

  private String template(String template, String[] in, Item item) {
    if (StringUtils.isEmpty(template)) {
      return null;
    }
    Matcher m = PLACEHOLDER.matcher(template);
    StringBuilder sb = new StringBuilder();
    while (m.find()) {
      String name = m.group(1);
      String value;
      if (ITEM_PLACEHOLDER.equals(name)) {
        value = item == null ? "" : item.value();
      } else if (POSITION_PLACEHOLDER.equals(name)) {
        value = item == null ? "" : String.valueOf(item.position());
      } else {
        Integer index = sourceColumnIndexes.get(name);
        value = index == null ? m.group() : StringUtils.defaultString(column(in, index));
      }
      m.appendReplacement(sb, Matcher.quoteReplacement(value));
    }
    m.appendTail(sb);
    return sb.toString();
  }

  /**
   * @return true if a column or item a template names has a value in this row
   */
  private boolean hasValue(String template, String[] in, Item item) {
    if (StringUtils.isEmpty(template)) {
      return false;
    }
    Matcher m = PLACEHOLDER.matcher(template);
    while (m.find()) {
      String name = m.group(1);
      if (ITEM_PLACEHOLDER.equals(name) || POSITION_PLACEHOLDER.equals(name)) {
        if (item != null) {
          return true;
        }
      } else {
        Integer index = sourceColumnIndexes.get(name);
        if (index != null && StringUtils.isNotBlank(column(in, index))) {
          return true;
        }
      }
    }
    return false;
  }

  /**
   * @return the value as the data package writer writes it: without tabs and line breaks, trimmed, null if nothing is
   * left. Rows are compared and merged by these values, so two values written the same are the same
   */
  public static String clean(String value) {
    return value == null ? null : StringUtils.trimToNull(WRITE_ESCAPES.matcher(value).replaceAll(""));
  }

  /**
   * @return the value trimmed, with runs of whitespace made one space
   */
  public static String normalize(String value) {
    return value == null ? "" : WHITESPACE.matcher(value).replaceAll(" ").trim();
  }

  /**
   * @return the key made from a value for a table: a version 5 UUID of the normalized value
   */
  public static String key(String table, String value) {
    UUID namespace = uuid5(URL_NAMESPACE, NAMESPACE_PREFIX + table);
    return uuid5(namespace, normalize(value)).toString();
  }

  static UUID uuid5(UUID namespace, String name) {
    MessageDigest sha1;
    try {
      sha1 = MessageDigest.getInstance("SHA-1");
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-1 not available", e);
    }
    ByteBuffer ns = ByteBuffer.allocate(16);
    ns.putLong(namespace.getMostSignificantBits());
    ns.putLong(namespace.getLeastSignificantBits());
    sha1.update(ns.array());
    byte[] hash = sha1.digest(name.getBytes(StandardCharsets.UTF_8));
    hash[6] = (byte) ((hash[6] & 0x0f) | 0x50);
    hash[8] = (byte) ((hash[8] & 0x3f) | 0x80);
    ByteBuffer bb = ByteBuffer.wrap(hash, 0, 16);
    return new UUID(bb.getLong(), bb.getLong());
  }

  /**
   * A row merged into the first one with the same key, though some values differ.
   *
   * @param key the merge key value
   * @param field the field whose values differ
   * @param first the value of the first row
   * @param firstLine the source line of the first row
   * @param other the value of the other row
   * @param otherLine the source line of the other row
   */
  public record Conflict(String key, String field, String first, long firstLine, String other, long otherLine) {}

  /**
   * @return the fields whose values differ between two rows with the same key; an empty value differs from nothing,
   * it's filled from the other row ({@link #fill})
   */
  public static List<Conflict> compare(List<String> columns, String key, String[] first, long firstLine,
                                       String[] other, long otherLine) {
    List<Conflict> conflicts = new ArrayList<>();
    for (int i = 0; i < first.length; i++) {
      if (StringUtils.isNotEmpty(first[i]) && StringUtils.isNotEmpty(other[i]) && !first[i].equals(other[i])) {
        conflicts.add(new Conflict(key, columns.get(i), first[i], firstLine, other[i], otherLine));
      }
    }
    return conflicts;
  }

  /**
   * Fills the empty values of a merged row from another row with the same key: a person's ID given on some rows only.
   */
  public static void fill(String[] merged, String[] other) {
    for (int i = 0; i < merged.length && i < other.length; i++) {
      if (StringUtils.isEmpty(merged[i]) && StringUtils.isNotEmpty(other[i])) {
        merged[i] = other[i];
      }
    }
  }
}
