package com.mall.common.autoconfigure;

import com.mall.common.config.InternalTokenFilter;
import com.mall.common.config.TraceIdFilter;
import com.mall.common.exception.GlobalExceptionHandler;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Import;

@AutoConfiguration
@Import({GlobalExceptionHandler.class, TraceIdFilter.class, InternalTokenFilter.class})
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class MallCommonAutoConfiguration {
}
