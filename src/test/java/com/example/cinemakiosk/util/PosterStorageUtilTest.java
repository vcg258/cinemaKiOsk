package com.example.cinemakiosk.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class PosterStorageUtilTest {
    private final PosterStorageUtil util = new PosterStorageUtil();

    @Test
    @DisplayName("이미지 확장자만 저장한다")
    void savesImagesOnly(@TempDir Path dir) throws Exception {
        ReflectionTestUtils.setField(util, "uploadDir", dir.toString());

        assertThat(util.saveFromFile("영화", "2027-01-01", new MockMultipartFile("file", "a.PNG", null, new byte[]{1})))
                .isEqualTo("/uploads/영화_2027-01-01.png");
        for (String name : new String[]{"a.html", "a.svg", "a.png.html"}) {
            assertThatIllegalArgumentException().isThrownBy(() ->
                    util.saveFromFile("영화", "2027-01-01", new MockMultipartFile("file", name, "image/png", new byte[]{1})));
        }
    }

    @Test
    @DisplayName("TMDB 이미지 주소가 아니면 요청을 보내지 않는다")
    void rejectsOtherHosts() {
        for (String url : new String[]{"http://127.0.0.1:8080/a.jpg", "https://image.tmdb.org.example.com/a.jpg",
                "http://image.tmdb.org/a.jpg", "https://image.tmdb.org@127.0.0.1/a.jpg"}) {
            assertThatIllegalArgumentException().isThrownBy(() -> util.saveFromUrl("영화", "2027-01-01", url));
        }
    }
}
