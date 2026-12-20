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
package org.eclipse.sensinact.filters.resource.selector.impl;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.function.Predicate;

import org.eclipse.sensinact.filters.location.api.LocationMatchFactory;
import org.eclipse.sensinact.gateway.filters.jts.geometry.JtsLocationMatchFactory;
import org.eclipse.sensinact.gateway.geojson.Coordinates;
import org.eclipse.sensinact.gateway.geojson.GeoJsonObject;
import org.eclipse.sensinact.gateway.geojson.LineString;
import org.eclipse.sensinact.gateway.geojson.Point;
import org.eclipse.sensinact.gateway.geojson.Polygon;
import org.junit.jupiter.api.Test;

/**
 * This test implementation tests the functionality with Eclipse JTS
 */
public class JtsLocationSelectionCriterionTest extends AbstractLocationSelectionCriterionTest {

    @Override
    protected LocationMatchFactory getLocationMatchFactory() {
        return new JtsLocationMatchFactory();
    }


    private static final Polygon SQUARE = new Polygon(List.of(List.of(new Coordinates(0, 0), new Coordinates(2, 0),
            new Coordinates(2, 2), new Coordinates(0, 2), new Coordinates(0, 0))), null, null);

    /** The patterns of the match types, and one that needs no meeting of the geometries */
    private static final List<String> WITHIN = List.of("**F**F***");
    private static final List<String> CONTAINS = List.of("******FF*");
    private static final List<String> DISJOINT = List.of("FF*FF****");
    private static final List<String> EXTERIORS = List.of("********2");

    @Test
    void aLocationTestedAgainGivesTheSameAnswer() {
        final Predicate<GeoJsonObject> within = new JtsLocationMatchFactory().toMatchPredicate(SQUARE, null, WITHIN);
        final Point inside = new Point(1, 1);
        final Point outside = new Point(5, 5);
        for (int i = 0; i < 3; i++) {
            assertTrue(within.test(inside));
            assertFalse(within.test(outside));
            // An equal location that is another object
            assertTrue(within.test(new Point(1, 1)));
        }
    }

    @Test
    void aDistantLocationMatchesOnlyThePatternsThatDoNotNeedAMeeting() {
        final JtsLocationMatchFactory factory = new JtsLocationMatchFactory();
        final Point far = new Point(50, 50);
        final LineString farLine = new LineString(List.of(new Coordinates(40, 40), new Coordinates(60, 60)), null,
                null);
        for (GeoJsonObject location : List.of(far, farLine)) {
            assertFalse(factory.toMatchPredicate(SQUARE, null, WITHIN).test(location));
            assertFalse(factory.toMatchPredicate(SQUARE, null, CONTAINS).test(location));
            assertTrue(factory.toMatchPredicate(SQUARE, null, DISJOINT).test(location));
            assertTrue(factory.toMatchPredicate(SQUARE, null, EXTERIORS).test(location));
        }
        // A line that crosses the square but has no point in it
        final LineString crossing = new LineString(List.of(new Coordinates(-1, 1), new Coordinates(3, 1)), null,
                null);
        assertFalse(factory.toMatchPredicate(SQUARE, null, WITHIN).test(crossing));
        assertFalse(factory.toMatchPredicate(SQUARE, null, DISJOINT).test(crossing));
    }

    @Test
    void withinARectangleIncludesItsBoundary() {
        final Predicate<GeoJsonObject> within = new JtsLocationMatchFactory().toMatchPredicate(SQUARE, null, WITHIN);
        assertTrue(within.test(new Point(0, 1)));
        assertTrue(within.test(new LineString(List.of(new Coordinates(0, 0), new Coordinates(2, 2)), null, null)));
        assertTrue(within.test(new LineString(List.of(new Coordinates(0, 0), new Coordinates(2, 0)), null, null)));
        assertFalse(within.test(new LineString(List.of(new Coordinates(1, 1), new Coordinates(3, 1)), null, null)));
        assertFalse(within.test(new Point(2.000001, 1)));
    }
}
