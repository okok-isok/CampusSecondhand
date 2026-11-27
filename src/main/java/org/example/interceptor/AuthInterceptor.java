package org.example.interceptor;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.ModelAndView;

//import javax.servlet.http.HttpServletRequest;
//import javax.servlet.http.HttpServletResponse;
//import javax.servlet.http.HttpSession;

 import jakarta.servlet.http.HttpServletRequest;
 import jakarta.servlet.http.HttpServletResponse;
 import jakarta.servlet.http.HttpSession;

@Component
public class AuthInterceptor implements HandlerInterceptor {
    @org.springframework.beans.factory.annotation.Autowired
    private org.example.service.UsersService users;

    // jackson序列化工具，用来把Result对象转成json返回给前端
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    /**
     * 前置拦截：controller执行【之前】执行
     * 返回true：放行，继续去执行controller
     * 返回false：拦截，不再进入controller
     */
    @Override
    public boolean preHandle(HttpServletRequest request,
                             HttpServletResponse response,
                             Object handler) throws Exception {

        // ==========【新增！必须加】放行OPTIONS预检请求，解决跨域问题 ==========
        if (request.getDispatcherType() == jakarta.servlet.DispatcherType.ERROR || "OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }

        String method = request.getMethod();
        String path = request.getRequestURI()
                .substring(request.getContextPath().length());

        /*
         * 商品列表、商品详情、商品评价允许匿名请求。
         * 非公开商品是否可见，由 Service 进一步判断。
         */
        boolean publicProductRequest =
                "GET".equalsIgnoreCase(method)
                        && ("/products".equals(path)
                        || path.matches("/products/[1-9][0-9]*")
                        || path.matches("/products/[1-9][0-9]*/reviews"));
        if (publicProductRequest) {
            return true;
        }

        // 1. 拿到当前请求的session
        HttpSession session = request.getSession(false);
        // 2. 从session中拿登录存入的用户信息（登录成功后我们会把user放到session，key叫loginUser）
        Object loginUser = null;
        if (session != null) {
            loginUser = session.getAttribute("loginUser");
            if (loginUser instanceof org.example.entity.Users user) {
                // Session 可能仍保存旧用户信息；每次受保护请求复查数据库，封禁/删除后拒绝访问。
                var current = users.getById(user.getId());
                if (current == null || current.getDeletedAt() != null || !"APPROVED".equals(current.getAuditStatus())) {
                    session.invalidate();
                    loginUser = null;
                }
            }
        }

        // 3. 判断：如果session里没有登录用户 → 未登录，拦截
        if (loginUser == null) {
            // 设置响应编码，防止中文乱码
            response.setContentType("application/json;charset=utf-8");
            // 构造统一返回结果：未登录
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            var result = Map.of("code", "UNAUTHENTICATED", "message", "未登录，请先登录");
            // 把result转成json字符串写回前端
            response.getWriter().write(OBJECT_MAPPER.writeValueAsString(result));
            // 返回false，拦截，不进controller
            return false;
        }

        // 有登录信息，放行
        return true;
    }

    /**
     * controller执行【之后】，视图渲染之前执行（我们这个项目暂时不用）
     */
    @Override
    public void postHandle(HttpServletRequest request,
                           HttpServletResponse response,
                           Object handler,
                           ModelAndView modelAndView) throws Exception {
    }

    /**
     * 整个请求全部完成之后（最后执行，一般用来做资源释放）
     */
    @Override
    public void afterCompletion(HttpServletRequest request,
                                HttpServletResponse response,
                                Object handler,
                                Exception ex) throws Exception {
    }
}
