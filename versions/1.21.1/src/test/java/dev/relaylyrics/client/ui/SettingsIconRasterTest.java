package dev.relaylyrics.client.ui;

import dev.relaylyrics.client.LyricsSettingsCatalog.Category;
import org.junit.jupiter.api.Test;
import java.util.Arrays;
import java.util.stream.Stream;
import static org.assertj.core.api.Assertions.assertThat;

class SettingsIconRasterTest {
    @Test void officialAssetsCoverEverySettingsCategoryAndScaleToTheFramebuffer() {
        var icons = Stream.concat(Arrays.stream(Category.values()).map(Category::name),
                Stream.of("close", "search", "eye", "chevron:0", "chevron:16")).toList();
        for (String name : icons) {
            var raster=SettingsIconRaster.render(name,18,3);
            assertThat(raster.width()).isEqualTo(54);
            int partial=0,visible=0;
            for(byte value:raster.alpha()) {int alpha=value&255;if(alpha>0) visible++;if(alpha>0 && alpha<255) partial++;}
            assertThat(visible).as(name).isGreaterThan(40);
            assertThat(partial).as(name).isGreaterThan(10);
        }
    }
}
