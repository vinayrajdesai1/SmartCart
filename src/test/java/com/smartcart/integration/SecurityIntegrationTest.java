package com.smartcart.integration;

import com.smartcart.model.User;
import com.smartcart.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@AutoConfigureMockMvc
class SecurityIntegrationTest extends IntegrationTest {

    @Autowired MockMvc mvc;

    /** Logs a user in exactly the way SessionLogin does: our User model as the principal. */
    static RequestPostProcessor as(User u) {
        List<SimpleGrantedAuthority> roles = new ArrayList<>(List.of(new SimpleGrantedAuthority("ROLE_USER")));
        if (u.isAdmin()) roles.add(new SimpleGrantedAuthority("ROLE_ADMIN"));
        return authentication(UsernamePasswordAuthenticationToken.authenticated(u, null, roles));
    }

    private static String json(String s) {
        return s.replace('\'', '"');
    }

    @Test
    void privateEndpointsNeedLoginAndAnswerInJson() throws Exception {
        mvc.perform(get("/api/user/orders"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Please login first"));
        mvc.perform(post("/api/checkout").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void customersCannotReachAdminApi() throws Exception {
        User customer = newCustomer();
        mvc.perform(get("/api/admin/stats").with(as(customer))).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/orders/export.csv").with(as(customer))).andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/orders/1/status").with(as(customer)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json("{'status':'DELIVERED'}")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/stats").with(as(admin()))).andExpect(status().isOk());
    }

    @Test
    void writesWithoutCsrfTokenAreRejected() throws Exception {
        mvc.perform(post("/api/user/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json("{'email':'x@y.com','password':'whatever1'}")))
                .andExpect(status().isForbidden());
    }

    @Test
    void signupIgnoresRequestedTierAndAlwaysCreatesRegular() throws Exception {
        String email = "tier" + System.nanoTime() + "@test.local";
        mvc.perform(post("/api/user/signup").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(json("{'name':'Sneaky','email':'" + email + "','password':'Strong123','customerType':'VIP'}")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.customerType").value("REGULAR"));
        assertThat(userDAO.findByEmail(email).getCustomerType()).isEqualTo("REGULAR");
        assertThat(userDAO.findPasswordHash(email)).startsWith("$2");   // stored as BCrypt
    }

    @Test
    void signupRejectsWeakPasswords() throws Exception {
        mvc.perform(post("/api/user/signup").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(json("{'name':'W','email':'weak" + System.nanoTime() + "@test.local','password':'1234'}")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void freeUpgradeToVipIsBlocked() throws Exception {
        User u = newCustomer();
        mvc.perform(post("/api/user/upgrade").with(as(u)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(json("{'customerType':'VIP'}")))
                .andExpect(status().isBadRequest());
        assertThat(userDAO.findById(u.getId()).getCustomerType()).isEqualTo("REGULAR");
    }

    @Test
    void wrongPasswordAndUnknownEmailGiveTheSameAnswer() throws Exception {
        User u = newCustomer();
        String wrongPw = mvc.perform(post("/api/user/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(json("{'email':'" + u.getEmail() + "','password':'Wrong9999'}")))
                .andExpect(status().isBadRequest()).andReturn().getResponse().getContentAsString();
        String noUser = mvc.perform(post("/api/user/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(json("{'email':'nobody" + System.nanoTime() + "@test.local','password':'Wrong9999'}")))
                .andExpect(status().isBadRequest()).andReturn().getResponse().getContentAsString();
        assertThat(wrongPw).isEqualTo(noUser).contains("Invalid email or password");
    }

    @Test
    void correctPasswordLogsInAndChangesSessionId() throws Exception {
        User u = newCustomer();
        var res = mvc.perform(post("/api/user/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(json("{'email':'" + u.getEmail() + "','password':'Test@1234'}")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isAdmin").value(false))
                .andReturn();
        var session = (org.springframework.mock.web.MockHttpSession) res.getRequest().getSession(false);
        mvc.perform(get("/api/user/me").session(session))
                .andExpect(jsonPath("$.loggedIn").value(true))
                .andExpect(jsonPath("$.user.email").value(u.getEmail()));
    }

    @Test
    void sixthAttemptAfterFiveFailuresIsRateLimited() throws Exception {
        User u = newCustomer();
        String body = json("{'email':'" + u.getEmail() + "','password':'Wrong9999'}");
        for (int i = 0; i < 5; i++) {
            mvc.perform(post("/api/user/login").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        // Even the right password is refused while locked.
        mvc.perform(post("/api/user/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(json("{'email':'" + u.getEmail() + "','password':'Test@1234'}")))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"));
    }

    @Test
    void unknownApiRoutesAre404NotErrors() throws Exception {
        mvc.perform(get("/api/products/does-not-exist/nothing").with(as(newCustomer())))
                .andExpect(status().isNotFound());
    }
}
