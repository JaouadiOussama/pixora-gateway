package io.github.jaouadioussama.pixora.gateway.media;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class MediaKeyTest {

  private static final String ID = "01932f4e-7b1a-7c3d-9e8f-0a1b2c3d4e5f";

  @ParameterizedTest
  @ValueSource(
      strings = {
        "profiles/" + ID + "/400.jpg",
        "profiles/" + ID + "/128.jpg",
        "posts/" + ID + "/0-1080.jpg",
        "posts/" + ID + "/9-320.jpg"
      })
  void shouldBuildTheKeyFromAProfileOrPostPath(String key) {
    assertThat(MediaKey.fromPath("/media/" + key)).contains(key);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/media",
        "/media/",
        "/media/profiles/",
        "/media/profiles/" + ID,
        "/media/profiles/" + ID + "/",
        "/media/profiles/" + ID + "/1080.jpg",
        "/media/profiles/" + ID + "/400.png",
        "/media/profiles/" + ID + "/400.jpg/",
        "/media/profiles/" + ID + "/400.jpg\n",
        "/media/profiles/" + ID + "/x/400.jpg",
        "/media/profiles/01932F4E-7B1A-7C3D-9E8F-0A1B2C3D4E5F/400.jpg",
        "/media/profiles/01932f4e-7b1a-4c3d-9e8f-0a1b2c3d4e5f/400.jpg",
        "/media/posts/" + ID + "/10-1080.jpg",
        "/media/posts/" + ID + "/400.jpg",
        "/media/profiles/../profiles/" + ID + "/400.jpg",
        "/media/profiles%2F" + ID + "/400.jpg",
        "/media/profiles%5C" + ID + "/400.jpg",
        "/media/profiles%252F" + ID + "/400.jpg",
        "/uploads/profiles/" + ID + "/400.jpg"
      })
  void shouldRejectAnyOtherPath(String path) {
    assertThat(MediaKey.fromPath(path)).isEmpty();
  }
}
