package top.syshub.viarp.convert;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;

import top.syshub.viarp.pack.PackFormat;
import top.syshub.viarp.pack.PackFormatRange;

/** 公开的已发行格式目录与单向升级路由契约。 */
class PackFormatHistoryBehaviorTest {

    @Test
    void exposesOnlyReleasedFormatsAndReadOnlyClientTargets() {
        assertThat(PackFormatHistory.knows(PackFormat.of(0))).isTrue();
        assertThat(PackFormatHistory.knows(PackFormat.of(0, 1))).isTrue();
        assertThat(PackFormatHistory.knows(PackFormat.of(65, 1))).isTrue();
        assertThat(PackFormatHistory.knows(PackFormat.of(97, 1))).isTrue();
        assertThat(PackFormatHistory.knows(PackFormat.of(104))).isTrue();
        assertThat(PackFormatHistory.knows(PackFormat.of(10))).isFalse();
        assertThat(PackFormatHistory.knows(PackFormat.of(23))).isFalse();
        assertThat(PackFormatHistory.knows(PackFormat.of(27))).isFalse();
        assertThat(PackFormatHistory.knows(PackFormat.UNKNOWN)).isFalse();

        List<PackFormat> clientFormats = PackFormatHistory.clientFormats();
        assertThat(clientFormats)
                .isSorted()
                .doesNotContain(PackFormat.of(0), PackFormat.of(0, 1), PackFormat.of(10))
                .startsWith(PackFormat.of(1))
                .endsWith(PackFormat.of(104))
                .allMatch(PackFormatHistory::knows);
        assertThatThrownBy(() -> clientFormats.add(PackFormat.of(105)))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void routeVisitsEveryReleasedFormatAboveSourceUpToTarget() {
        assertThat(PackFormatHistory.route(PackFormat.of(8), PackFormat.of(12)))
                .containsExactly(PackFormat.of(9), PackFormat.of(11), PackFormat.of(12));
        assertThat(PackFormatHistory.route(PackFormat.of(65), PackFormat.of(66)))
                .containsExactly(PackFormat.of(65, 1), PackFormat.of(65, 2), PackFormat.of(66));
        assertThat(PackFormatHistory.route(PackFormat.of(97, 1), PackFormat.of(104)))
                .containsExactly(PackFormat.of(98), PackFormat.of(99), PackFormat.of(100),
                        PackFormat.of(100, 1), PackFormat.of(100, 2), PackFormat.of(101),
                        PackFormat.of(102), PackFormat.of(103), PackFormat.of(104));
    }

    @Test
    void routeRejectsUnreleasedNonUpgradeAndBeyondLastClientTargets() {
        assertThatThrownBy(() -> PackFormatHistory.route(PackFormat.of(10), PackFormat.of(12)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PackFormatHistory.route(PackFormat.of(8), PackFormat.of(10)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PackFormatHistory.route(PackFormat.of(12), PackFormat.of(12)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PackFormatHistory.route(PackFormat.of(12), PackFormat.of(9)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PackFormatHistory.route(PackFormat.of(104), PackFormat.of(105)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void latestDeclaredPicksHighestReleasedFormatInsideRange() {
        assertThat(PackFormatHistory.latestDeclared(
                new PackFormatRange(PackFormat.of(1), PackFormat.of(10))))
                .isEqualTo(PackFormat.of(9));
        assertThat(PackFormatHistory.latestDeclared(
                new PackFormatRange(PackFormat.of(65), PackFormat.of(65, 2))))
                .isEqualTo(PackFormat.of(65, 2));
        assertThat(PackFormatHistory.latestDeclared(
                new PackFormatRange(PackFormat.of(69), PackFormat.of(75, Integer.MAX_VALUE))))
                .isEqualTo(PackFormat.of(75));
        assertThat(PackFormatHistory.latestDeclared(PackFormatRange.single(PackFormat.of(0))))
                .isEqualTo(PackFormat.UNKNOWN);
        assertThat(PackFormatHistory.latestDeclared(PackFormatRange.single(PackFormat.of(10))))
                .isEqualTo(PackFormat.UNKNOWN);
    }
}
