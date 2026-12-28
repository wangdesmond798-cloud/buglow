-- 禅道截图共享二进制存储：成员间只有 MySQL 共享，同步者下载后写入本表，其他成员本机按需落地
CREATE TABLE IF NOT EXISTS `zentao_image` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `file_id` VARCHAR(64) NOT NULL COMMENT '禅道文件ID',
  `file_name` VARCHAR(128) NOT NULL COMMENT '本地文件名，如 zentao-58596.png',
  `content_type` VARCHAR(64) NOT NULL DEFAULT 'image/png' COMMENT '图片 MIME 类型',
  `content` LONGBLOB NOT NULL COMMENT '图片二进制',
  `byte_size` INT NOT NULL DEFAULT 0 COMMENT '字节数',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_zentao_image_name` (`file_name`),
  KEY `idx_zentao_image_file_id` (`file_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='禅道同步截图共享二进制存储';
