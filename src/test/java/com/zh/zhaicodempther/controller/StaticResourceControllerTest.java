package com.zh.zhaicodempther.controller;

import com.zh.zhaicodempther.model.entity.App;
import com.zh.zhaicodempther.service.AppService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.servlet.HandlerMapping;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 静态资源预览的应用存在性校验测试。
 * <p>
 * 只验证“查库闸门”本身，不依赖 tmp 目录下的真实文件：应用存在的用例走目录重定向分支，
 * 既能证明请求越过了校验，又不会因文件缺失产生误判。
 *
 * @author zh
 */
@ExtendWith(MockitoExtension.class)
class StaticResourceControllerTest {

    @Mock
    private AppService appService;

    @InjectMocks
    private StaticResourceController staticResourceController;

    /**
     * 构造只带路径映射属性的请求；resourcePath 为空时命中 301 分支，不读磁盘
     */
    private MockHttpServletRequest dirRequest(String deployKey) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/static/" + deployKey);
        request.setAttribute(HandlerMapping.PATH_WITHIN_HANDLER_MAPPING_ATTRIBUTE, "/static/" + deployKey);
        return request;
    }

    @Test
    @DisplayName("应用不存在或已删除时返回 404")
    void missingAppReturns404() {
        when(appService.getById(123L)).thenReturn(null);

        ResponseEntity<?> response = staticResourceController.serveStaticResource("html_123", dirRequest("html_123"));

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
        verify(appService).getById(123L);
    }

    @Test
    @DisplayName("应用存在时通过校验，继续走原有目录重定向逻辑")
    void existingAppPassesGate() {
        when(appService.getById(2129207529285795840L)).thenReturn(new App());

        String deployKey = "html_2129207529285795840";
        ResponseEntity<?> response = staticResourceController.serveStaticResource(deployKey, dirRequest(deployKey));

        assertEquals(HttpStatus.MOVED_PERMANENTLY, response.getStatusCode());
        verify(appService).getById(2129207529285795840L);
    }

    @Test
    @DisplayName("目录名尾部不是数字时直接 404，不查库")
    void nonNumericAppIdRejectedWithoutDb() {
        ResponseEntity<?> response = staticResourceController.serveStaticResource(
                "multi_file_abc", dirRequest("multi_file_abc"));

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
        verifyNoInteractions(appService);
    }

    @Test
    @DisplayName("缺少分隔符或尾部为空时直接 404，不查库")
    void malformedDeployKeyRejectedWithoutDb() {
        assertEquals(HttpStatus.NOT_FOUND,
                staticResourceController.serveStaticResource("html123", dirRequest("html123")).getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND,
                staticResourceController.serveStaticResource("html_", dirRequest("html_")).getStatusCode());
        verifyNoInteractions(appService);
    }

    @Test
    @DisplayName("尾部数字溢出 Long 时直接 404，不查库")
    void overflowAppIdRejectedWithoutDb() {
        String deployKey = "html_99999999999999999999";

        ResponseEntity<?> response = staticResourceController.serveStaticResource(deployKey, dirRequest(deployKey));

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
        verifyNoInteractions(appService);
    }
}
