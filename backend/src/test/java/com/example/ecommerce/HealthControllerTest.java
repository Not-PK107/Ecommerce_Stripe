package com.example.ecommerce;

import com.example.ecommerce.config.CatalystRequestFilter;
import com.example.ecommerce.controller.HealthController;
import com.zc.common.ZCProject;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class HealthControllerTest {

    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new HealthController()).build();

    @Test
    void healthEndpointReturnsUpWithoutExternalCalls() throws Exception {
        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void catalystRequestFilterSkipsHealthAndFaviconRoutes() throws Exception {
        ObjectProvider<ZCProject> provider = mock(ObjectProvider.class);
        CatalystRequestFilter filter = new CatalystRequestFilter(provider, true);

        for (String path : new String[]{"/api/health", "/favicon.ico"}) {
            MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
            MockHttpServletResponse response = new MockHttpServletResponse();
            FilterChain chain = mock(FilterChain.class);

            filter.doFilter(request, response, chain);
            verify(chain).doFilter(request, response);
        }

        verifyNoInteractions(provider);
    }
}
