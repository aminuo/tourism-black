package com.example.tourismblack.controller;

import com.example.tourismblack.common.ResponseResult;
import com.example.tourismblack.entity.User;
import com.example.tourismblack.repository.UserRepository;
import com.example.tourismblack.utils.JWTUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestTemplate;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;

@RestController
@CrossOrigin
@RequestMapping("/api")
public class LoginController {

    @Autowired
    private UserRepository userRepository;

    // 微信小程序appid和secret，从配置文件中读取
    @Value("${wx.appid}")
    private String appid;

    @Value("${wx.secret}")
    private String secret;

    private static final String WX_LOGIN_URL = "https://api.weixin.qq.com/sns/jscode2session?appid=%s&secret=%s&js_code=%s&grant_type=authorization_code";

    // 密码使用 BCrypt 加盐哈希存储
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    // 账号用户名的合法格式：4-20 位字母、数字或下划线
    private static final Pattern USERNAME_PATTERN = Pattern.compile("^[a-zA-Z0-9_]{4,20}$");

    // 账号用户没有微信 openid，用固定前缀 + 用户名合成唯一 openid，
    // 这样现有按 openid 查用户的逻辑无需改动
    private static final String PWD_OPENID_PREFIX = "pwd_";

    @PostMapping("/login")
    public ResponseResult<Map<String, Object>> login(@RequestBody Map<String, String> request) {
        String code = request.get("code");
        if (code == null || code.isEmpty()) {
            Map<String, Object> errorData = new HashMap<>();
            errorData.put("message", "code不能为空");
            return ResponseResult.error(400, errorData);
        }

        try {
            // 调用微信接口验证code
            RestTemplate restTemplate = new RestTemplate();
            String url = String.format(WX_LOGIN_URL, appid, secret, code);
            String response = restTemplate.getForObject(url, String.class);

            // 解析微信返回的结果
            ObjectMapper objectMapper = new ObjectMapper();
            Map<String, Object> wxResult = objectMapper.readValue(response, Map.class);

            // 检查是否有错误
            if (wxResult.containsKey("errcode")) {
                Map<String, Object> errorData = new HashMap<>();
                errorData.put("message", "微信登录失败：" + wxResult.get("errmsg"));
                return ResponseResult.error(500, errorData);
            }

            // 获取openid和session_key
            String openid = (String) wxResult.get("openid");
            String sessionKey = (String) wxResult.get("session_key");

            // 处理用户信息
            User user = userRepository.findByOpenid(openid);
            if (user == null) {
                // 首次登录，创建新用户
                user = new User();
                user.setOpenid(openid);
                user.setSessionKey(sessionKey);
                userRepository.save(user);
            } else {
                // 非首次登录，更新session_key
                user.setSessionKey(sessionKey);
                userRepository.save(user);
            }

            // 生成token
            String token = JWTUtil.generateToken(openid);

            // 返回token和用户信息
            Map<String, Object> result = new HashMap<>();
            result.put("token", token);
            result.put("openid", openid);
            result.put("userId", user.getId());

            return ResponseResult.success(result);
        } catch (Exception e) {
            e.printStackTrace();
            Map<String, Object> errorData = new HashMap<>();
            errorData.put("message", "登录失败：" + e.getMessage());
            return ResponseResult.error(500, errorData);
        }
    }

    /**
     * 账号密码注册，注册成功直接签发 token 完成登录
     */
    @PostMapping("/register")
    public ResponseResult<Map<String, Object>> register(@RequestBody Map<String, String> request) {
        String username = request.get("username");
        username = username == null ? "" : username.trim();
        String password = request.get("password");

        if (!USERNAME_PATTERN.matcher(username).matches()) {
            return buildError(400, "用户名需为4-20位字母、数字或下划线");
        }
        if (password == null || password.length() < 6 || password.length() > 32) {
            return buildError(400, "密码长度需在6-32位之间");
        }
        if (userRepository.findByUsername(username) != null) {
            return buildError(409, "用户名已存在");
        }

        User user = new User();
        user.setOpenid(PWD_OPENID_PREFIX + username);
        // session_key 列非空，账号用户没有微信 session，写空串占位
        user.setSessionKey("");
        user.setUsername(username);
        // 默认昵称取用户名，个人页可直接展示
        user.setNickName(username);
        user.setPasswordHash(passwordEncoder.encode(password));

        try {
            userRepository.save(user);
        } catch (DataIntegrityViolationException e) {
            // 并发注册同一用户名时由唯一索引兜底
            return buildError(409, "用户名已存在");
        }

        return ResponseResult.success(buildLoginResult(user));
    }

    /**
     * 账号密码登录
     */
    @PostMapping("/login-password")
    public ResponseResult<Map<String, Object>> loginByPassword(@RequestBody Map<String, String> request) {
        String username = request.get("username");
        username = username == null ? "" : username.trim();
        String password = request.get("password");

        User user = userRepository.findByUsername(username);
        // 用户不存在、未设置密码、密码错误统一返回同一提示，不暴露具体原因
        if (user == null || user.getPasswordHash() == null || password == null
                || !passwordEncoder.matches(password, user.getPasswordHash())) {
            return buildError(401, "用户名或密码错误");
        }

        return ResponseResult.success(buildLoginResult(user));
    }

    private Map<String, Object> buildLoginResult(User user) {
        Map<String, Object> result = new HashMap<>();
        result.put("token", JWTUtil.generateToken(user.getOpenid()));
        result.put("userId", user.getId());
        result.put("username", user.getUsername());
        result.put("nickName", user.getNickName());
        result.put("avatarUrl", user.getAvatarUrl());
        return result;
    }

    private ResponseResult<Map<String, Object>> buildError(int code, String message) {
        Map<String, Object> errorData = new HashMap<>();
        errorData.put("message", message);
        return ResponseResult.error(code, errorData);
    }

    @GetMapping("/getUserInfo")
    public ResponseResult<Map<String, Object>> getUserInfo(@RequestHeader("token") String token) {
        try {
            // 验证token
            if (!JWTUtil.validateToken(token)) {
                Map<String, Object> errorData = new HashMap<>();
                errorData.put("message", "token无效或已过期");
                return ResponseResult.error(401, errorData);
            }

            // 从token中提取openid
            String openid = JWTUtil.getOpenidFromToken(token);
            if (openid == null) {
                Map<String, Object> errorData = new HashMap<>();
                errorData.put("message", "无法从token中获取openid");
                return ResponseResult.error(401, errorData);
            }

            // 根据openid查询用户信息
            User user = userRepository.findByOpenid(openid);
            if (user == null) {
                Map<String, Object> errorData = new HashMap<>();
                errorData.put("message", "用户不存在");
                return ResponseResult.error(404, errorData);
            }

            // 返回用户信息
            Map<String, Object> result = new HashMap<>();
            result.put("id", user.getId());
            result.put("openid", user.getOpenid());
            result.put("avatarUrl", user.getAvatarUrl());
            result.put("nickName", user.getNickName());
            result.put("gender", user.getGender());
            result.put("phone", user.getPhone());
            result.put("email", user.getEmail());

            return ResponseResult.success(result);
        } catch (Exception e) {
            e.printStackTrace();
            Map<String, Object> errorData = new HashMap<>();
            errorData.put("message", "获取用户信息失败：" + e.getMessage());
            return ResponseResult.error(500, errorData);
        }
    }

    @PostMapping("/updateUserInfo")
    public ResponseResult<Map<String, Object>> updateUserInfo(@RequestHeader("token") String token,
            @RequestBody Map<String, Object> request) {
        try {
            // 验证token
            if (!JWTUtil.validateToken(token)) {
                Map<String, Object> errorData = new HashMap<>();
                errorData.put("message", "token无效或已过期");
                return ResponseResult.error(401, errorData);
            }

            // 从token中提取openid
            String openid = JWTUtil.getOpenidFromToken(token);
            if (openid == null) {
                Map<String, Object> errorData = new HashMap<>();
                errorData.put("message", "无法从token中获取openid");
                return ResponseResult.error(401, errorData);
            }

            // 根据openid查询用户信息
            User user = userRepository.findByOpenid(openid);
            if (user == null) {
                Map<String, Object> errorData = new HashMap<>();
                errorData.put("message", "用户不存在");
                return ResponseResult.error(404, errorData);
            }

            // 更新用户信息
            if (request.containsKey("avatarUrl")) {
                user.setAvatarUrl((String) request.get("avatarUrl"));
            }
            if (request.containsKey("nickName")) {
                user.setNickName((String) request.get("nickName"));
            }
            if (request.containsKey("gender")) {
                user.setGender((Integer) request.get("gender"));
            }
            if (request.containsKey("phone")) {
                user.setPhone((String) request.get("phone"));
            }
            if (request.containsKey("email")) {
                user.setEmail((String) request.get("email"));
            }

            // 保存更新后的用户信息
            userRepository.save(user);

            // 返回更新后的用户信息
            Map<String, Object> result = new HashMap<>();
            result.put("id", user.getId());
            result.put("openid", user.getOpenid());
            result.put("avatarUrl", user.getAvatarUrl());
            result.put("nickName", user.getNickName());
            result.put("gender", user.getGender());
            result.put("phone", user.getPhone());
            result.put("email", user.getEmail());

            return ResponseResult.success(result);
        } catch (Exception e) {
            e.printStackTrace();
            Map<String, Object> errorData = new HashMap<>();
            errorData.put("message", "更新用户信息失败：" + e.getMessage());
            return ResponseResult.error(500, errorData);
        }
    }
}