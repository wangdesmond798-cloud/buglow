package cn.bugflow.framework.audit;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import cn.bugflow.framework.audit.AuditLog;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface AuditLogMapper extends BaseMapper<AuditLog> {
}
