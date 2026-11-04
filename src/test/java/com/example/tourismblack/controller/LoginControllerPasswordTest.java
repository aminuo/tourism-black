package com.example.tourismblack.controller;

import com.example.tourismblack.entity.User;
import com.example.tourismblack.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 账号密码注册/登录的自检用例，仓储层用内存 Map 模拟，不依赖数据库
 */
class LoginControllerPasswordTest {

    private final Map<String, User> users = new HashMap<>();
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        UserRepository userRepository = mock(UserRepository.class);
        when(userRepository.findByUsername(anyString()))
                .thenAnswer(invocation -> users.get(invocation.<String>getArgument(0)));
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> {
            User user = invocation.getArgument(0);
            user.setId(users.size() + 1);
            users.put(user.getUsername(), user);
            return user;
        });

        LoginController controller = new LoginController();
        ReflectionTestUtils.setField(controller, "userRepository", userRepository);
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    void registerStoresHashAndLoginSucceeds() throws Exception {
        mockMvc.perform(post("/api/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"tester01\",\"password\":\"123456\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.token").isNotEmpty());

        User saved = users.get("tester01");
        assertNotNull(saved);
        assertEquals("pwd_tester01", saved.getOpenid());
        assertNotEquals("123456", saved.getPasswordHash());
        assertTrue(saved.getPasswordHash().startsWith("$2"));

        mockMvc.perform(post("/api/login-password").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"tester01\",\"password\":\"123456\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.token").isNotEmpty());
    }

    @Test
    void duplicateUsernameIsRejected() throws Exception {
        String body = "{\"username\":\"tester01\",\"password\":\"123456\"}";
        mockMvc.perform(post("/api/register").contentType(MediaType.APPLICATION_JSON).content(body));
        mockMvc.perform(post("/api/register").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(409));
    }

    @Test
    void wrongPasswordAndUnknownUserShareSameMessage() throws Exception {
        mockMvc.perform(post("/api/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"tester01\",\"password\":\"123456\"}"));

        String expected = "用户名或密码错误";
        mockMvc.perform(post("/api/login-password").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"tester01\",\"password\":\"wrong-pass\"}"))
                .andExpect(jsonPath("$.code").value(401))
                .andExpect(jsonPath("$.data.message").value(expected));

        mockMvc.perform(post("/api/login-password").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"nobody01\",\"password\":\"123456\"}"))
                .andExpect(jsonPath("$.code").value(401))
                .andExpect(jsonPath("$.data.message").value(expected));
    }

    @Test
    void invalidUsernameAndShortPasswordAreRejected() throws Exception {
        mockMvc.perform(post("/api/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"ab\",\"password\":\"123456\"}"))
                .andExpect(jsonPath("$.code").value(400));

        mockMvc.perform(post("/api/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"tester01\",\"password\":\"123\"}"))
                .andExpect(jsonPath("$.code").value(400));
    }
}
