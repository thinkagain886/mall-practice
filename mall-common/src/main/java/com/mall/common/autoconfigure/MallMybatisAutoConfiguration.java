package com.mall.common.autoconfigure;

import com.mall.common.config.MybatisMetaObjectHandler;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.annotation.Import;

@AutoConfiguration
@ConditionalOnClass(name = "com.baomidou.mybatisplus.core.handlers.MetaObjectHandler")
@Import(MybatisMetaObjectHandler.class)
public class MallMybatisAutoConfiguration {
}
