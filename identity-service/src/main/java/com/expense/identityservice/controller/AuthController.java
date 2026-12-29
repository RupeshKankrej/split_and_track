package com.expense.identityservice.controller;

import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.expense.identityservice.dto.RegisterRequest;
import com.expense.identityservice.entity.User;
import com.expense.identityservice.entity.UserStatus;
import com.expense.identityservice.repository.UserRepository;
import com.expense.identityservice.security.JwtUtil;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    @Autowired
    private UserRepository userRepo;
    @Autowired
    private JwtUtil jwtUtil;
    @Autowired
    private PasswordEncoder passwordEncoder;

    @PostMapping("/register")
    public ResponseEntity<?> register(@Valid @RequestBody RegisterRequest request) {
        User existingUser = userRepo.findByEmail(request.getEmail());

        if (existingUser != null) {
            if (existingUser.getStatus() == UserStatus.INVITED) {
                existingUser.setPassword(passwordEncoder.encode(request.getPassword()));
                existingUser.setName(request.getName()); // Update name if they want
                existingUser.setStatus(UserStatus.ACTIVE);
                userRepo.save(existingUser);
                return ResponseEntity.ok("Account claimed successfully! You can now see your groups.");
            }

            return ResponseEntity.badRequest().body("Email already exists");
        }

        User user = new User();
        user.setName(request.getName());
        user.setEmail(request.getEmail());
        user.setPassword(passwordEncoder.encode(request.getPassword()));
        user.setStatus(UserStatus.ACTIVE);
        try {
            userRepo.save(user);
        } catch (DataIntegrityViolationException e) { // two sign-ups with the same email at once
            return ResponseEntity.badRequest().body("Email already exists");
        }
        return ResponseEntity.ok().body("User registered successfully");
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody User loginRequest) {
        User user = userRepo.findByEmail(loginRequest.getEmail());

        if (user != null && passwordEncoder.matches(loginRequest.getPassword(), user.getPassword())) {
            String token = jwtUtil.generateToken(user.getId(), user.getEmail());

            return ResponseEntity.ok(Map.of(
                    "token", token,
                    "id", user.getId(),
                    "name", user.getName(),
                    "email", user.getEmail()));
        }
        return ResponseEntity.status(401).body("Invalid credentials");
    }
}
