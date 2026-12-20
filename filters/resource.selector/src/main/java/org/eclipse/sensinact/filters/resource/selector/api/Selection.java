/*********************************************************************
* Copyright (c) 2024 Contributors to the Eclipse Foundation.
*
* This program and the accompanying materials are made
* available under the terms of the Eclipse Public License 2.0
* which is available at https://www.eclipse.org/legal/epl-2.0/
*
* SPDX-License-Identifier: EPL-2.0
*
* Contributors:
*   Kentyou - initial implementation
**********************************************************************/
package org.eclipse.sensinact.filters.resource.selector.api;

import java.util.Arrays;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.eclipse.sensinact.filters.resource.selector.jackson.SelectionDeserializer;
import org.jspecify.annotations.Nullable;

import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Defines a selection for the name of a token in the URI
 */
@JsonDeserialize(using = SelectionDeserializer.class)
public record Selection(
        /**
         * The value to match
         */
        String value,
        /**
         * The type of matching to use
         */
        @Nullable
        MatchType type,
        /**
         * If true then the result of the test will be negated
         */
        @Nullable
        boolean negate) {

    /**
     * Shortcut constructor for an exact selection
     * @param value
     */
    public Selection(String value) {
        this(value, MatchType.EXACT, false);
    }

    public Selection {
        if(type == null) {
            type = MatchType.EXACT;
        }
    }

    public Predicate<String> asPredicate() {
        return switch(type) {
            case EXACT:
                yield value::equals;
            case REGEX: {
                // A list of names joined as (a|b|c) is matched by a set: the regex engine tries each alternative
                // in turn, for each name tested
                final Set<String> names = literalAlternation(value);
                yield names != null ? names::contains : Pattern.compile(value).asMatchPredicate();
            }
            case REGEX_REGION:
                yield Pattern.compile(value).asPredicate();
            default:
                throw new UnsupportedOperationException("Unknown selection type " + type);
        };
    }

    /**
     * The names that this selection can match, when there are a known number of them
     *
     * @return the names, or <code>null</code> if the selection can match names that cannot be listed
     */
    public Set<String> names() {
        if (negate) {
            return null;
        }
        return switch (type) {
            case EXACT -> Set.of(value);
            case REGEX -> literalAlternation(value);
            default -> null;
        };
    }

    /**
     * Alternatives made only of characters that are literals in a regex, joined by <code>|</code>, optionally in
     * one group
     */
    private static final Pattern LITERAL_ALTERNATION = Pattern
            .compile("\\(?([-\\w~:@!,;=%&#'\"<>/ ]+(?:\\|[-\\w~:@!,;=%&#'\"<>/ ]+)*)\\)?");

    /**
     * Reads a regex as a list of names, when it is one
     *
     * @param regex the regex
     * @return the names the regex matches, or <code>null</code> if it is not a plain list of names
     */
    private static Set<String> literalAlternation(final String regex) {
        final Matcher matcher = LITERAL_ALTERNATION.matcher(regex);
        // A parenthesis on one side only is not a group, the regex engine must report it
        if (!matcher.matches() || regex.startsWith("(") != regex.endsWith(")")) {
            return null;
        }
        return Set.of(Arrays.stream(matcher.group(1).split("\\|")).distinct().toArray(String[]::new));
    }

    public static enum MatchType {
        /**
         * The value must exactly equal the name of the selected item
         */
        EXACT,
        /**
         * The value will be treated as a regular expression
         * which must match the entire name of the selected item
         */
        REGEX,
        /**
         * The value will be treated as a regular expression
         * which must match some part of the name of the selected item
         */
        REGEX_REGION;
    }
}
