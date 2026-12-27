package com.gpt.comms.opengraph;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

@DisplayName("The links people share for bullet")
class AppStoreControllerTest {

  private final AppStoreController controller = new AppStoreController();

  @BeforeEach
  void origin() {
    ReflectionTestUtils.setField(controller, "publicOrigin", "https://outpostmessaging.com");
  }

  @Test
  @DisplayName("the TestFlight link previews with its own card and opens TestFlight")
  void testFlight() {
    assertThat(controller.testFlight().getBody())
        .contains("<title>•bullet Library Update | TestFlight</title>")
        .contains("og:image\" content=\"https://outpostmessaging.com/shareimg/bullet-testflight-0.7.0.png\"")
        .contains("og:url\" content=\"https://outpostmessaging.com/share/bullet/testflight\"")
        .contains("window.location.replace(\"https://testflight.apple.com/join/2yF6hF62\")")
        .contains("<a href=\"https://testflight.apple.com/join/2yF6hF62\"")
        .contains("Redirecting to TestFlight...");
  }

  @Test
  @DisplayName("the App Store link keeps its card and opens the App Store")
  void appStore() {
    assertThat(controller.appStore().getBody())
        .contains("<title>•bullet | App Store</title>")
        .contains("og:image\" content=\"https://outpostmessaging.com/shareimg/bullet.png\"")
        .contains("og:url\" content=\"https://apps.apple.com/us/app/bullet/id6812961777\"")
        .contains("window.location.replace(\"https://apps.apple.com/us/app/bullet/id6812961777\")")
        .contains("Redirecting to the App Store...");
  }
}
