package cn.bugflow.bug.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import cn.bugflow.bug.entity.SyncLog;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface SyncLogMapper extends BaseMapper<SyncLog> {
}
