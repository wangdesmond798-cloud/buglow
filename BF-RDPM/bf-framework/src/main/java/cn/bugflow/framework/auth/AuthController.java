package cn.bugflow.framework.auth;

import cn.bugflow.framework.common.R;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {
    private final AuthService authService;

    @PostMapping("/login")
    public R<LoginResult> login(@Valid @RequestBody LoginRequest request) {
        return R.ok(authService.login(request));
    }

    @GetMapping("/me")
    public R<LoginUser> me() {
        return R.ok(authService.current());
    }

    @PostMapping("/logout")
    public R<Void> logout(HttpServletRequest request) {
        authService.logout(AuthInterceptor.resolveToken(request));
        return R.ok();
    }

    @GetMapping("/theme")
    public R<String> getTheme() {
        return R.ok(authService.getTheme());
    }

    @PutMapping("/theme")
    public R<Void> saveTheme(@RequestBody ThemeSaveRequest request) {
        authService.saveTheme(request.getSettings());
        return R.ok();
    }

    @GetMapping("/theme/default")
    public R<String> getOrgDefaultTheme() {
        return R.ok(authService.getOrgDefaultTheme());
    }

    @PutMapping("/theme/default")
    public R<Void> saveOrgDefaultTheme(@RequestBody ThemeSaveRequest request) {
        authService.saveOrgDefaultTheme(request.getSettings());
        return R.ok();
    }
}
