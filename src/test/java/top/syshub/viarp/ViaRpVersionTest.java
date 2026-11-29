package top.syshub.viarp;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ViaRpVersionTest {

    @Test
    void versionIsResolvedFromMetadata() {
        String version = ViaRpVersion.get();
        assertThat(version).isNotNull().isNotBlank();
        assertThat(version).doesNotContain("${");
        assertThat(ViaRpVersion.get()).isSameAs(version);
    }
}
