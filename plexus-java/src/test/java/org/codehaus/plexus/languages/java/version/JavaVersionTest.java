package org.codehaus.plexus.languages.java.version;

/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */

import java.util.NoSuchElementException;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/*
 * Parsing is lazy, only triggered when comparing
 */
class JavaVersionTest {
    @Test
    void parse() {
        assertThat(JavaVersion.parse("1.4").compareTo(JavaVersion.parse("1.4.2")))
                .isNegative();
        assertThat(JavaVersion.parse("1.4").compareTo(JavaVersion.parse("1.5"))).isNegative();
        assertThat(JavaVersion.parse("1.8").compareTo(JavaVersion.parse("9"))).isNegative();

        assertThat(JavaVersion.parse("1.4").compareTo(JavaVersion.parse("1.4"))).isZero();
        assertThat(JavaVersion.parse("1.4.2").compareTo(JavaVersion.parse("1.4.2")))
                .isZero();
        assertThat(JavaVersion.parse("9").compareTo(JavaVersion.parse("9"))).isZero();

        assertThat(JavaVersion.parse("1.4.2").compareTo(JavaVersion.parse("1.4")))
                .isPositive();
        assertThat(JavaVersion.parse("1.5").compareTo(JavaVersion.parse("1.4"))).isPositive();
        assertThat(JavaVersion.parse("9").compareTo(JavaVersion.parse("1.8"))).isPositive();
    }

    @Test
    void versionNamingExamples() {
        // All GA (FCS) versions are ordered based on the standard dot-notation. For example: 1.3.0 < 1.3.0_01 < 1.3.1 <
        // 1.3.1_01.
        // Source: http://www.oracle.com/technetwork/java/javase/versioning-naming-139433.html

        assertThat(JavaVersion.parse("1.3.0").compareTo(JavaVersion.parse("1.3.0_01")))
                .isNegative();
        assertThat(JavaVersion.parse("1.3.0_01").compareTo(JavaVersion.parse("1.3.1")))
                .isNegative();
        assertThat(JavaVersion.parse("1.3.1").compareTo(JavaVersion.parse("1.3.1_01")))
                .isNegative();

        assertThat(JavaVersion.parse("1.3.0").compareTo(JavaVersion.parse("1.3.0-b24")))
                .isNegative();
    }

    @Test
    void jep223Short() {
        // http://openjdk.java.net/jeps/223
        assertThat(JavaVersion.parse("9-ea").compareTo(JavaVersion.parse("9"))).isNegative();
        assertThat(JavaVersion.parse("9").compareTo(JavaVersion.parse("9.0.1"))).isNegative();
        assertThat(JavaVersion.parse("9.0.1").compareTo(JavaVersion.parse("9.0.2")))
                .isNegative();
        assertThat(JavaVersion.parse("9.0.2").compareTo(JavaVersion.parse("9.1.2")))
                .isNegative();
        assertThat(JavaVersion.parse("9.1.2").compareTo(JavaVersion.parse("9.1.3")))
                .isNegative();
        assertThat(JavaVersion.parse("9.1.3").compareTo(JavaVersion.parse("9.1.4")))
                .isNegative();
        assertThat(JavaVersion.parse("9.1.4").compareTo(JavaVersion.parse("9.2.4")))
                .isNegative();
    }

    @Test
    void isAtLeastString() {
        JavaVersion base = JavaVersion.parse("7");
        assertTrue(base.isAtLeast("7"));
        assertFalse(base.isAtLeast("8"));
    }

    @Test
    void isAtLeastVersion() {
        // e.g. can I use the module-path, which is supported since java 9
        JavaVersion j9 = JavaVersion.parse("9");
        assertFalse(JavaVersion.parse("8").isAtLeast(j9));
        assertTrue(JavaVersion.parse("9").isAtLeast(j9));
    }

    @Test
    void isBeforeString() {
        JavaVersion base = JavaVersion.parse("7");
        assertFalse(base.isBefore("7"));
        assertTrue(base.isBefore("8"));
    }

    @Test
    void isBeforeStringVersion() {
        // e.g. can I use -XX:MaxPermSize, which has been removed in Java 9
        JavaVersion j9 = JavaVersion.parse("9");
        assertTrue(JavaVersion.parse("8").isBefore(j9));
        assertFalse(JavaVersion.parse("9").isBefore(j9));
    }

    @Test
    void equals() {
        JavaVersion seven = JavaVersion.parse("7");
        JavaVersion other = JavaVersion.parse("7");

        assertThat(seven).isEqualTo(seven);
        assertEquals(seven, other);
        assertNotEquals(null, seven);
        assertNotEquals(seven, new Object());
        assertNotEquals(seven, JavaVersion.parse("8"));
    }

    @Test
    void hascode() {
        JavaVersion seven = JavaVersion.parse("7");
        JavaVersion other = JavaVersion.parse("7");

        assertEquals(seven.hashCode(), other.hashCode());
    }

    @Test
    void oneDotVersionIsTheSameAsItsMajorVersion() {
        JavaVersion oneDot = JavaVersion.parse("1.8");
        JavaVersion major = JavaVersion.parse("8");

        assertEquals(oneDot, major);
        assertEquals(oneDot.hashCode(), major.hashCode());
        assertThat(oneDot).isEqualByComparingTo(major);
        assertTrue(oneDot.isAtLeast("7"));
        assertTrue(major.isBefore("1.9"));
        assertTrue(JavaVersion.parse("1.8.0_302").isAtLeast("8"));
    }

    @Test
    void compareSegmentsWithoutDigits() {
        assertThat(JavaVersion.parse("x")).isEqualByComparingTo(JavaVersion.parse("x"));
        assertThat(JavaVersion.parse("x")).isLessThan(JavaVersion.parse("y"));
        assertThat(JavaVersion.parse("9.x")).isLessThan(JavaVersion.parse("9.0"));
    }

    @Test
    void compareSegmentsLongerThanInt() {
        JavaVersion timestamp = JavaVersion.parse("17.0.9.20261223120000");

        assertThat(timestamp.isAtLeast("17.0.9")).isTrue();
        assertThat(timestamp.isBefore("17.0.10")).isTrue();
        assertThat(timestamp.isBefore("17.0.9.20261223120001")).isTrue();
        assertThat(JavaVersion.parse("20261223120000").compareTo(JavaVersion.parse("9")))
                .isPositive();
        assertThat(JavaVersion.parse("9").compareTo(JavaVersion.parse("20261223120000")))
                .isNegative();
        assertThat(JavaVersion.parse("00020261223120000").compareTo(JavaVersion.parse("20261223120000")))
                .isZero();

        // unlike compareTo, equals does not ignore leading zeros
        assertThat(JavaVersion.parse("00020261223120000")).isNotEqualTo(JavaVersion.parse("20261223120000"));

        // next to the highest long and int
        assertThat(JavaVersion.parse("9223372036854775808")).isGreaterThan(JavaVersion.parse("9223372036854775807"));
        assertThat(JavaVersion.parse("2147483648")).isGreaterThan(JavaVersion.parse("2147483647"));
        assertThat(JavaVersion.parse("2147483647")).isLessThan(JavaVersion.parse("2147483648"));

        // the suffix counts when the numbers are the same
        assertThat(JavaVersion.parse("20261223120000-ea")).isLessThan(JavaVersion.parse("20261223120000"));
        assertThat(JavaVersion.parse("20261223120001-ea")).isGreaterThan(JavaVersion.parse("20261223120000"));
    }

    @Test
    void testToString() {
        assertEquals("7", JavaVersion.parse("7").toString());

        assertEquals("!@#$%^&*()", JavaVersion.parse("!@#$%^&*()").toString(), "Raw version should not be parsed");
    }

    @Test
    void asMajor() {
        assertEquals(JavaVersion.parse("2"), JavaVersion.parse("1.2").asMajor());
        assertEquals(JavaVersion.parse("5.0"), JavaVersion.parse("5.0").asMajor());
        // only shift one time
        assertEquals("1.2", JavaVersion.parse("1.1.2").asMajor().asMajor().toString());
    }

    @Test
    void asMajorEquals() {
        JavaVersion version = JavaVersion.parse("1.2");
        assertEquals(version, version.asMajor());
    }

    @Test
    void valueWithGroups() {
        assertThat(JavaVersion.parse("1").getValue(1)).isEqualTo("1");
        assertThat(JavaVersion.parse("1").getValue(2)).isEqualTo("1.0");
        assertThat(JavaVersion.parse("1").getValue(3)).isEqualTo("1.0.0");
        assertThat(JavaVersion.parse("2.1").getValue(1)).isEqualTo("2");
        assertThat(JavaVersion.parse("2.1").getValue(2)).isEqualTo("2.1");
        assertThat(JavaVersion.parse("2.1").getValue(3)).isEqualTo("2.1.0");
        assertThat(JavaVersion.parse("3.2.1").getValue(1)).isEqualTo("3");
        assertThat(JavaVersion.parse("3.2.1").getValue(2)).isEqualTo("3.2");
        assertThat(JavaVersion.parse("3.2.1").getValue(3)).isEqualTo("3.2.1");
    }

    @Test
    void getValueSkipsEmptySegments() {
        assertThat(JavaVersion.parse("1..8").getValue(2)).isEqualTo("1.8");
        assertThat(JavaVersion.parse("1..8").getValue(3)).isEqualTo("1.8.0");
        assertThat(JavaVersion.parse(".8").getValue(1)).isEqualTo("8");
    }

    @Test
    void getValueWithoutSegmentsThrowsNoSuchElement() {
        assertThrows(NoSuchElementException.class, () -> JavaVersion.parse("").getValue(1));
        assertThrows(NoSuchElementException.class, () -> JavaVersion.parse(".").getValue(1));
    }

    @Test
    void getMajorVersion() {
        assertEquals(8, JavaVersion.parse("1.8").getMajorVersion());
        assertEquals(11, JavaVersion.parse("11.0.2").getMajorVersion());
        assertEquals(21, JavaVersion.parse("21-ea").getMajorVersion());
        assertEquals(25, JavaVersion.parse("25").getMajorVersion());
    }
}
