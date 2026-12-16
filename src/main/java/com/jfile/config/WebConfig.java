package com.jfile.config;

import com.jfile.security.AuthInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.resource.PathResourceResolver;

import java.io.IOException;

/**
 * Web 层配置：API 鉴权拦截 + SPA 路由回退。
 * 非 /api、非 /ws 的 GET 请求若静态资源不存在，回退到 index.html，
 * 让前端路由（如 /files、/clipboard）刷新不 404。
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final AuthInterceptor authInterceptor;

    public WebConfig(AuthInterceptor authInterceptor) {
        this.authInterceptor = authInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(authInterceptor)
                .addPathPatterns("/api/v2/**")
                .excludePathPatterns("/api/v2/auth/**");
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/**")
                .addResourceLocations("classpath:/static/")
                .resourceChain(false)
                .addResolver(new SpaResourceResolver());
    }

    /** SPA 回退解析器：API/WS 路径不回退，带扩展名的缺失资源如实 404。 */
    static class SpaResourceResolver extends PathResourceResolver {
        @Override
        protected Resource getResource(String resourcePath, Resource location) throws IOException {
            if (resourcePath.startsWith("api/") || resourcePath.startsWith("ws/")) {
                return null;
            }
            if (!resourcePath.isEmpty() && !resourcePath.endsWith("/")) {
                Resource requested = super.getResource(resourcePath, location);
                if (requested != null && requested.exists() && requested.isReadable()) {
                    return requested;
                }
            }
            String lastSegment = resourcePath.substring(resourcePath.lastIndexOf('/') + 1);
            if (lastSegment.contains(".")) {
                // 形如 app.js / logo.png 的静态资源缺失时不要拿 index.html 糊弄
                return null;
            }
            Resource index = location.createRelative("index.html");
            return index.exists() && index.isReadable() ? index : null;
        }
    }
}
