/*
 * ViaResourcePack — automatic resource pack version conversion for Fabric clients.
 * Copyright (C) 2026 Dainsleif
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;

import top.syshub.viarp.pack.PackFormat;
import top.syshub.viarp.pack.PackFormatRange;

class PackFormatHistoryTest {

    @Test
    void knowsReleasedAndRejectsSkippedFormats() {
        assertThat(PackFormatHistory.knows(PackFormat.of(0))).isTrue();
        assertThat(PackFormatHistory.knows(PackFormat.of(0, 1))).isTrue();
        assertThat(PackFormatHistory.knows(PackFormat.of(65, 1))).isTrue();
        assertThat(PackFormatHistory.knows(PackFormat.of(97, 1))).isTrue();
        assertThat(PackFormatHistory.knows(PackFormat.of(104))).isTrue();

        assertThat(PackFormatHistory.knows(PackFormat.of(10))).isFalse();
        assertThat(PackFormatHistory.knows(PackFormat.of(23))).isFalse();
        assertThat(PackFormatHistory.knows(PackFormat.of(27))).isFalse();
        assertThat(PackFormatHistory.knows(PackFormat.UNKNOWN)).isFalse();
    }

    @Test
    void routeFollowsOnlyReleasedFormatsUpwardAndStopsAtLastClientTarget() {
        List<PackFormat> steps = PackFormatHistory.route(PackFormat.of(8), PackFormat.of(12));
        assertThat(steps).containsExactly(PackFormat.of(9), PackFormat.of(11), PackFormat.of(12));

        List<PackFormat> minorSteps = PackFormatHistory.route(PackFormat.of(65), PackFormat.of(66));
        assertThat(minorSteps).containsExactly(
                PackFormat.of(65, 1), PackFormat.of(65, 2), PackFormat.of(66));

        assertThatThrownBy(() -> PackFormatHistory.route(PackFormat.of(12), PackFormat.of(12)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PackFormatHistory.route(PackFormat.of(12), PackFormat.of(9)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PackFormatHistory.route(PackFormat.of(97, 1), PackFormat.of(98)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void latestDeclaredSelectsHighestReleasedFormatInsideRange() {
        assertThat(PackFormatHistory.latestDeclared(new PackFormatRange(PackFormat.of(1), PackFormat.of(10))))
                .isEqualTo(PackFormat.of(9));
        assertThat(PackFormatHistory.latestDeclared(new PackFormatRange(PackFormat.of(65), PackFormat.of(65, 2))))
                .isEqualTo(PackFormat.of(65, 2));
        assertThat(PackFormatHistory.latestDeclared(PackFormatRange.single(PackFormat.of(0))))
                .isEqualTo(PackFormat.UNKNOWN);
        assertThat(PackFormatHistory.latestDeclared(PackFormatRange.single(PackFormat.of(10))))
                .isEqualTo(PackFormat.UNKNOWN);
    }
}
