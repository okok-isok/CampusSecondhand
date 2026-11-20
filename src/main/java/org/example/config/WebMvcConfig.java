package org.example.config;
import org.example.interceptor.AuthInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.beans.factory.annotation.Autowired;


@Configuration
public class WebMvcConfig implements WebMvcConfigurer {
    @Autowired
    private AuthInterceptor authInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(authInterceptor)
                .addPathPatterns("/**") //拦截全部接口
                .excludePathPatterns(
                        "/captchas", //验证码公开
                        "/registrations", //注册公开
                        "/session", //登录公开
                        "/files/**", //图片读取公开
                        "/products", //商品列表公开浏览
                        "/products/*", //商品详情公开浏览
                        "/shops/*" //店铺公开
                );
    }
}
