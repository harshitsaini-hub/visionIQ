package com.visioniq;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = {"visioniq.ai.fail-fast=false"})
class VisionIQApplicationTests {

    @Test
    void contextLoads() {
    }
}
