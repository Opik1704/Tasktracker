package com.site.webapp.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FileRateLimitFilterTest {

    private final FileRateLimitFilter filter = new FileRateLimitFilter();

    @Test
    void filtersMultipartTaskWritesWithinContextPath() {
        MockHttpServletRequest create = new MockHttpServletRequest("POST", "/tracker/all-tasks");
        create.setContextPath("/tracker");
        create.setContentType("multipart/form-data; boundary=test");
        assertFalse(filter.shouldNotFilter(create));

        MockHttpServletRequest update = new MockHttpServletRequest("POST", "/all-tasks/update");
        update.setContentType("Multipart/Form-Data; boundary=test");
        assertFalse(filter.shouldNotFilter(update));

        update.setContentType("application/x-www-form-urlencoded");
        assertTrue(filter.shouldNotFilter(update));

        assertTrue(filter.shouldNotFilter(new MockHttpServletRequest("GET", "/all-tasks")));
    }
}
