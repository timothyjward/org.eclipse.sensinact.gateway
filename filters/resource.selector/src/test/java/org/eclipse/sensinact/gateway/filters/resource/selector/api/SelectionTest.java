/*********************************************************************
* Copyright (c) 2026 Contributors to the Eclipse Foundation.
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
package org.eclipse.sensinact.gateway.filters.resource.selector.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import org.eclipse.sensinact.filters.resource.selector.api.Selection;
import org.eclipse.sensinact.filters.resource.selector.api.Selection.MatchType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * A REGEX selection must match what the regex engine matches, whether or not it is read as a list of names
 */
public class SelectionTest {

    private static final List<String> NAMES = List.of("", "a", "b", "c", "ab", "a|b", "(a|b)", "(a)", "a b",
            "stop-0001", "stop-0002", "stop-0001x", "xstop-0001", "STOP-0001", "a.b", "axb", "a:b", "é", "a(", "a)",
            "\"q\"", "<t>", "a/b", "x#y", "100%");

    @ParameterizedTest
    @ValueSource(strings = { "a", "(a)", "a|b", "(a|b)", "(a|b|c)", "(stop-0001|stop-0002)", "a b|c", "a|a|b",
            "(a:b|a/b|x#y|100%|\"q\"|<t>)", "a.b", "a.b|c", "(a)|(b)", "((a|b))", "a||b", "|a",
            "a|", "(?i)stop-0001", "stop-000[12]", "a*", "(a|b)+", "é", "\\(a\\)", "[(]a[)]" })
    void sameAsTheRegexEngine(String regex) {
        final Predicate<String> selection = new Selection(regex, MatchType.REGEX, false).asPredicate();
        final Predicate<String> engine = Pattern.compile(regex).asMatchPredicate();
        for (String name : NAMES) {
            assertEquals(engine.test(name), selection.test(name), () -> regex + " on " + name);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "(a|b", "a|b)", "(" })
    void invalidRegexStillFails(String regex) {
        assertThrows(PatternSyntaxException.class,
                () -> new Selection(regex, MatchType.REGEX, false).asPredicate());
    }

    @Test
    void namesOfAListedSelection() {
        assertEquals(Set.of("a"), new Selection("a").names());
        assertEquals(Set.of("a", "b"), new Selection("(a|b)", MatchType.REGEX, false).names());
    }

    @ParameterizedTest
    @ValueSource(strings = { "a*", "stop-000[12]", "(?i)a" })
    void noNamesForAPattern(String regex) {
        assertNull(new Selection(regex, MatchType.REGEX, false).names());
        assertNull(new Selection(regex, MatchType.REGEX_REGION, false).names());
    }

    @Test
    void noNamesWhenNegated() {
        assertNull(new Selection("a", MatchType.EXACT, true).names());
    }
}
