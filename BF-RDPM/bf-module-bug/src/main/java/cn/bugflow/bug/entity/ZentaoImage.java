package cn.bugflow.bug.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 禅道截图共享二进制存储（成员间仅共享 MySQL，截图由本机按需落地） */
@Data
@TableName("zentao_image")
public class ZentaoImage {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String fileId;
    private String fileName;
    private String contentType;
    private byte[] content;
    private Integer byteSize;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
