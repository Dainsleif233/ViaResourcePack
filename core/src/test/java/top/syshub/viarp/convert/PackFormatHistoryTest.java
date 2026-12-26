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
        // 97.1 之后每个发行节点都能走到：26.4 / 26.4.1 的客户端目标就是 104.0。
        assertThat(PackFormatHistory.route(PackFormat.of(97, 1), PackFormat.of(104)))
                .containsExactly(PackFormat.of(98), PackFormat.of(99), PackFormat.of(100),
                        PackFormat.of(100, 1), PackFormat.of(100, 2), PackFormat.of(101),
                        PackFormat.of(102), PackFormat.of(103), PackFormat.of(104));
        assertThatThrownBy(() -> PackFormatHistory.route(PackFormat.of(104), PackFormat.of(105)))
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
