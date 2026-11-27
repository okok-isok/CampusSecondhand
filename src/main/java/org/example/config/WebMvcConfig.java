package org.example.config;
import org.example.interceptor.AuthInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.beans.factory.annotation.Autowired;


@Configuration
public class WebMvcConfig implements WebMvcConfigurer {//`WebMvcConfigurer` 是 Spring MVC 提供的**回调接口**
    @Autowired
    private AuthInterceptor authInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // ========== 这一行：把拦截器注册到 registry ==========
        registry.addInterceptor(authInterceptor)
                // 拦截规则：要拦截哪些路径
                .addPathPatterns("/**") //拦截全部接口
                // 放行白名单：不拦截哪些路径
                .excludePathPatterns(
                        "/captchas", //验证码公开
                        "/registrations", //注册公开
                        "/session", //登录公开
                        "/admin/session", // 管理员登录，角色由认证接口校验
                        "/files/**", // 允许进入上传/读取控制器，具体上传权限及私有文件访问由业务层校验
                        "/shops/*" //店铺公开
                );
    }
}
