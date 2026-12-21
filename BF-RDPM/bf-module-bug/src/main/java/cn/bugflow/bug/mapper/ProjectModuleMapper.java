package cn.bugflow.bug.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import cn.bugflow.bug.entity.ProjectModule;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ProjectModuleMapper extends BaseMapper<ProjectModule> {

    /** 密码列不随实体查询返回，仅在编辑/同步时按需读取密文 */
    @Select("SELECT issue_password FROM project_module WHERE id = #{id}")
    String selectPasswordById(Long id);
}
