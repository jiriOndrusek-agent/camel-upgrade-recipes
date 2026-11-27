/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.camel.upgrade.camel418_3;

import org.apache.camel.upgrade.AbstractCamelJavaVisitor;
import org.apache.camel.upgrade.AbstractCamelXmlVisitor;
import org.apache.camel.upgrade.AbstractCamelYamlVisitor;
import org.apache.camel.upgrade.RecipesUtil;
import org.openrewrite.Cursor;
import org.openrewrite.ExecutionContext;
import org.openrewrite.Option;
import org.openrewrite.Preconditions;
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;
import org.openrewrite.internal.ListUtils;
import org.openrewrite.java.MethodMatcher;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaType;
import org.openrewrite.marker.Markers;
import org.openrewrite.xml.tree.Xml;
import org.openrewrite.yaml.tree.Yaml;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Recipe that renames Camel headers across all DSL types (Java, Simple expressions, XML, YAML).
 * Supports both single header rename and bulk rename using a map.
 *
 * Example YAML configuration (bulk rename):
 * <pre>
 * - org.apache.camel.upgrade.camel418_3.RenameHeaders:
 *     headerMappings:
 *       kafka.TOPIC: CamelKafkaTopic
 *       kafka.PARTITION: CamelKafkaPartition
 *       kafka.KEY: CamelKafkaKey
 * </pre>
 *
 * Example YAML configuration (single rename):
 * <pre>
 * - org.apache.camel.upgrade.camel418_3.RenameHeaders:
 *     oldHeaderName: kafka.TOPIC
 *     newHeaderName: CamelKafkaTopic
 * </pre>
 *
 * With {@code onlySetters: true} a header is renamed only where a route sets it: {@code setHeader} in the Java DSL
 * and on a {@code Message}, {@code <setHeader name="...">} in the XML DSL and {@code setHeader: name:} in the YAML DSL.
 * Reads ({@code getHeader}, {@code ${header.x}}, {@code header("x")}) stay. For a header that a consumer still sets
 * under the old name while a producer now reads a new one. In that mode a single rename can also rename the qualified
 * constant ({@code constantClass}, {@code oldConstantName}) and the Endpoint DSL header name builder method
 * ({@code oldHeaderNameBuilderMethod}) passed to {@code setHeader}.
 * <pre>
 * - org.apache.camel.upgrade.camel418_3.RenameHeaders:
 *     oldHeaderName: CamelPubNubChannel
 *     newHeaderName: CamelPubNubOverrideChannel
 *     onlySetters: true
 * </pre>
 */
public class RenameHeaders extends Recipe {

    @Option(displayName = "Header mappings",
            description = "Map of old header names to new header names (for bulk rename)",
            example = "kafka.TOPIC: CamelKafkaTopic",
            required = false)
    Map<String, String> headerMappings;

    @Option(displayName = "Old header name",
            description = "The old header name to replace (for single rename)",
            example = "kafka.TOPIC",
            required = false)
    String oldHeaderName;

    @Option(displayName = "New header name",
            description = "The new header name to use (for single rename)",
            example = "CamelKafkaTopic",
            required = false)
    String newHeaderName;

    @Option(displayName = "Only setters",
            description = "Rename the header only where it is set, not where it is read (default false)",
            required = false)
    Boolean onlySetters;

    @Option(displayName = "Constant class",
            description = "Fully qualified class of the header constants (single rename with onlySetters)",
            example = "org.apache.camel.component.pubnub.PubNubConstants", required = false)
    String constantClass;

    @Option(displayName = "Old constant name",
            description = "The constant holding the old header name (single rename with onlySetters)",
            example = "CHANNEL", required = false)
    String oldConstantName;

    @Option(displayName = "New constant name",
            description = "The constant holding the new header name (single rename with onlySetters)",
            example = "OVERRIDE_CHANNEL", required = false)
    String newConstantName;

    @Option(displayName = "Old header name builder method",
            description = "Method pattern of the Endpoint DSL header name builder method of the old header (single rename with onlySetters)",
            example = "org.apache.camel.builder.endpoint.dsl.PubNubEndpointBuilderFactory.PubNubHeaderNameBuilder pubNubChannel()",
            required = false)
    String oldHeaderNameBuilderMethod;

    @Option(displayName = "New header name builder method name",
            description = "Name of the Endpoint DSL header name builder method of the new header (single rename with onlySetters)",
            example = "pubNubOverrideChannel", required = false)
    String newHeaderNameBuilderMethod;

    public RenameHeaders() {
    }

    public RenameHeaders(Map<String, String> headerMappings) {
        this.headerMappings = headerMappings;
    }

    public RenameHeaders(String oldHeaderName, String newHeaderName) {
        this.oldHeaderName = oldHeaderName;
        this.newHeaderName = newHeaderName;
    }

    public void setHeaderMappings(Map<String, String> headerMappings) {
        this.headerMappings = headerMappings;
    }

    public void setOldHeaderName(String oldHeaderName) {
        this.oldHeaderName = oldHeaderName;
    }

    public void setNewHeaderName(String newHeaderName) {
        this.newHeaderName = newHeaderName;
    }

    public void setOnlySetters(Boolean onlySetters) {
        this.onlySetters = onlySetters;
    }

    public void setConstantClass(String constantClass) {
        this.constantClass = constantClass;
    }

    public void setOldConstantName(String oldConstantName) {
        this.oldConstantName = oldConstantName;
    }

    public void setNewConstantName(String newConstantName) {
        this.newConstantName = newConstantName;
    }

    public void setOldHeaderNameBuilderMethod(String oldHeaderNameBuilderMethod) {
        this.oldHeaderNameBuilderMethod = oldHeaderNameBuilderMethod;
    }

    public void setNewHeaderNameBuilderMethod(String newHeaderNameBuilderMethod) {
        this.newHeaderNameBuilderMethod = newHeaderNameBuilderMethod;
    }

    @Override
    public String getDisplayName() {
        return "Rename Camel header(s) across all DSLs";
    }

    @Override
    public String getDescription() {
        return "Renames Camel header(s) from old name(s) to new name(s) across all DSL types: " +
               "Java method calls (.setHeader, .getHeader), Simple expressions (${header.name}), " +
               "XML DSL (<setHeader name=\"...\">), and YAML DSL (setHeader.name). " +
               "Supports both single header rename (oldHeaderName/newHeaderName) and bulk rename (headerMappings). " +
               "With onlySetters, renames only where the header is set, not where it is read. " +
               "Only migrates safe contexts to avoid false positives.";
    }

    @Override
    public List<Recipe> getRecipeList() {
        List<Recipe> recipes = new ArrayList<>();

        // Bulk rename using map
        if (headerMappings != null) {
            for (Map.Entry<String, String> entry : headerMappings.entrySet()) {
                recipes.add(Boolean.TRUE.equals(onlySetters) ?
                        new SetterRename(entry.getKey(), entry.getValue(), null) :
                        createHeaderRenameRecipe(entry.getKey(), entry.getValue()));
            }
        }

        // Single rename using oldHeaderName/newHeaderName
        if (oldHeaderName != null && newHeaderName != null) {
            recipes.add(Boolean.TRUE.equals(onlySetters) ?
                    new SetterRename(oldHeaderName, newHeaderName, this) :
                    createHeaderRenameRecipe(oldHeaderName, newHeaderName));
        }

        return recipes;
    }

    private Recipe createHeaderRenameRecipe(String oldName, String newName) {
        return new Recipe() {
            @Override
            public String getDisplayName() {
                return "Rename header: " + oldName + " → " + newName;
            }

            @Override
            public String getDescription() {
                return "Renames header '" + oldName + "' to '" + newName + "' across all DSLs";
            }

            @Override
            public List<Recipe> getRecipeList() {
                return Arrays.asList(
                    new RenameHeaderInJavaMethod(oldName, newName),
                    new RenameHeaderInSimpleExpression(oldName, newName),
                    new RenameHeaderInXmlDsl(oldName, newName),
                    new RenameHeaderInYamlDsl(oldName, newName)
                );
            }
        };
    }

    /** Renames a header only where it is set; {@code options} (constant, builder method) is null for a bulk rename. */
    private static final class SetterRename extends Recipe {
        private final String oldName;
        private final String newName;
        private final RenameHeaders options;

        SetterRename(String oldName, String newName, RenameHeaders options) {
            this.oldName = oldName;
            this.newName = newName;
            this.options = options;
        }

        @Override
        public String getDisplayName() {
            return "Rename header where it is set: " + oldName + " → " + newName;
        }

        @Override
        public String getDescription() {
            return "Renames header '" + oldName + "' to '" + newName + "' in setHeader of the Java, XML and YAML DSLs " +
                   "and in Message.setHeader, but not where the header is read";
        }

        @Override
        public List<Recipe> getRecipeList() {
            return Arrays.asList(new JavaRecipe(this), new XmlRecipe(this), new YamlRecipe(this));
        }
    }

    private abstract static class Part extends Recipe {
        final SetterRename rename;
        final RenameHeaders options;

        Part(SetterRename rename) {
            this.rename = rename;
            this.options = rename.options != null ? rename.options : new RenameHeaders();
        }

        @Override
        public String getDescription() {
            return rename.getDescription();
        }
    }

    private static final class JavaRecipe extends Part {
        JavaRecipe(SetterRename rename) {
            super(rename);
        }

        @Override
        public String getDisplayName() {
            return "Rename a header where it is set in Java";
        }

        @Override
        public TreeVisitor<?, ExecutionContext> getVisitor() {
            return RecipesUtil.newVisitor(new AbstractCamelJavaVisitor() {
                private final String MESSAGE_SET_HEADER = "org.apache.camel.Message setHeader(String, Object)";
                // matchOverrides=true: the DSL method is invoked on ProcessorDefinition subtypes (RouteDefinition, ...)
                private final MethodMatcher dslSetHeader
                        = new MethodMatcher("org.apache.camel.model.ProcessorDefinition setHeader(String, ..)", true);
                private final MethodMatcher builderMethod = options.oldHeaderNameBuilderMethod == null ?
                        null : new MethodMatcher(options.oldHeaderNameBuilderMethod);

                @Override
                protected J.MethodInvocation doVisitMethodInvocation(J.MethodInvocation method, ExecutionContext ctx) {
                    J.MethodInvocation mi = super.doVisitMethodInvocation(method, ctx);
                    if (mi.getArguments().isEmpty() ||
                        !(getMethodMatcher(MESSAGE_SET_HEADER).matches(mi) || dslSetHeader.matches(mi))) {
                        return mi;
                    }
                    Expression renamed = rename(mi.getArguments().get(0));
                    return renamed == mi.getArguments().get(0) ? mi : mi.withArguments(ListUtils.mapFirst(mi.getArguments(), a -> renamed));
                }

                private Expression rename(Expression arg) {
                    if (arg instanceof J.Literal literal && rename.oldName.equals(literal.getValue())) {
                        return literal.withValue(rename.newName).withValueSource("\"" + rename.newName + "\"");
                    }
                    if (options.constantClass != null && options.oldConstantName != null && options.newConstantName != null) {
                        if (arg instanceof J.FieldAccess fa && isOldConstant(fa.getName().getFieldType())) {
                            return fa.withName(fa.getName().withSimpleName(options.newConstantName)
                                    .withFieldType(withName(fa.getName().getFieldType())));
                        }
                        // a statically imported constant is left alone: its import would need the rename too
                    }
                    if (builderMethod != null && options.newHeaderNameBuilderMethod != null &&
                        arg instanceof J.MethodInvocation call && builderMethod.matches(call)) {
                        return call.withName(call.getName().withSimpleName(options.newHeaderNameBuilderMethod));
                    }
                    return arg;
                }

                private boolean isOldConstant(JavaType.Variable field) {
                    return field != null && options.oldConstantName.equals(field.getName()) &&
                           field.getOwner() instanceof JavaType.FullyQualified owner &&
                           options.constantClass.equals(owner.getFullyQualifiedName());
                }

                private JavaType.Variable withName(JavaType.Variable field) {
                    return field.withName(options.newConstantName);
                }
            });
        }
    }

    private static final class XmlRecipe extends Part {
        XmlRecipe(SetterRename rename) {
            super(rename);
        }

        @Override
        public String getDisplayName() {
            return "Rename a header where it is set in the XML DSL";
        }

        @Override
        public TreeVisitor<?, ExecutionContext> getVisitor() {
            return Preconditions.check(RecipesUtil.camelXmlDslPrecondition(), new AbstractCamelXmlVisitor() {
                @Override
                public Xml.Tag doVisitTag(Xml.Tag tag, ExecutionContext ctx) {
                    Xml.Tag t = super.doVisitTag(tag, ctx);
                    if (!"setHeader".equals(t.getName())) {
                        return t;
                    }
                    return t.withAttributes(ListUtils.map(t.getAttributes(), attr ->
                            "name".equals(attr.getKeyAsString()) && rename.oldName.equals(attr.getValueAsString()) ?
                                    attr.withValue(new Xml.Attribute.Value(attr.getValue().getId(), "", Markers.EMPTY,
                                            attr.getValue().getQuote(), rename.newName)) :
                                    attr));
                }
            });
        }
    }

    private static final class YamlRecipe extends Part {
        YamlRecipe(SetterRename rename) {
            super(rename);
        }

        @Override
        public String getDisplayName() {
            return "Rename a header where it is set in the YAML DSL";
        }

        @Override
        public TreeVisitor<?, ExecutionContext> getVisitor() {
            return Preconditions.check(RecipesUtil.camelYamlDslPrecondition(), new AbstractCamelYamlVisitor() {
                @Override
                protected void clearLocalCache() {
                    // nothing cached
                }

                @Override
                public Yaml.Mapping.Entry doVisitMappingEntry(Yaml.Mapping.Entry entry, ExecutionContext ctx) {
                    Yaml.Mapping.Entry e = super.doVisitMappingEntry(entry, ctx);
                    if ("name".equals(e.getKey().getValue()) && e.getValue() instanceof Yaml.Scalar scalar &&
                        rename.oldName.equals(scalar.getValue()) && "setHeader".equals(enclosingKey())) {
                        return e.withValue(scalar.withValue(rename.newName));
                    }
                    return e;
                }

                /** Key of the nearest mapping entry enclosing the current one ({@code setHeader} for its name). */
                private String enclosingKey() {
                    Cursor c = getCursor().getParent();
                    while (c != null) {
                        if (c.getValue() instanceof Yaml.Mapping.Entry parent) {
                            return parent.getKey().getValue();
                        }
                        c = c.getParent();
                    }
                    return null;
                }
            });
        }
    }
}
