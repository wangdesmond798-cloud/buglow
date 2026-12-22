-- 幂等：系统配置表（组织默认主题等键值）
CREATE TABLE IF NOT EXISTS `sys_config` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `config_key`  VARCHAR(64)  NOT NULL                COMMENT '配置键',
  `config_value` MEDIUMTEXT      DEFAULT NULL        COMMENT '配置值（JSON/文本）',
  `remark`      VARCHAR(255)     DEFAULT NULL        COMMENT '备注',
  `updated_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_config_key` (`config_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='系统配置';
