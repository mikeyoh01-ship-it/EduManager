package kr.co.eduinsoft.eduops.organization.mapper;

import kr.co.eduinsoft.eduops.organization.service.DirectoryService.*;
import org.apache.ibatis.annotations.*;

import java.util.List;
import java.util.UUID;

public interface DirectoryMapper {
    @Select("""
            SELECT id, name, active, version FROM edu.organization_department
            WHERE organization_id=#{org} ORDER BY active DESC, name, id
            """)
    List<Department> departments(@Param("org") UUID org);

    @Select("""
            SELECT id, department_id, name, phone, email, COALESCE(active,false) AS active, version
            FROM edu.organization_contact WHERE organization_id=#{org}
            ORDER BY COALESCE(active,false) DESC, name, id
            """)
    List<Contact> contacts(@Param("org") UUID org);

    @Select("""
            SELECT EXISTS (SELECT 1 FROM edu.organization_contact
                WHERE organization_id=#{org} AND department_id=#{id} AND active)
            """)
    boolean hasActiveContacts(@Param("org") UUID org, @Param("id") UUID id);

    @Select("""
            SELECT EXISTS (SELECT 1 FROM edu.organization_department
                WHERE organization_id=#{org} AND id != #{id} AND lower(btrim(name)) = lower(#{name}))
            """)
    boolean duplicateName(@Param("org") UUID org, @Param("id") UUID id, @Param("name") String name);

    @Insert("""
            INSERT INTO edu.organization_department(id,organization_id,name,updated_by)
            VALUES (#{d.id},#{org},#{d.name},#{actor}) ON CONFLICT DO NOTHING
            """)
    int addDepartment(@Param("org") UUID org, @Param("d") Department value, @Param("actor") UUID actor);

    @Update("""
            UPDATE edu.organization_department SET name=#{d.name}, active=#{d.active}, version=version+1,
                updated_at=now(), updated_by=#{actor}
            WHERE organization_id=#{org} AND id=#{d.id} AND version=#{d.version}
            """)
    int editDepartment(@Param("org") UUID org, @Param("d") Department value, @Param("actor") UUID actor);

    @Select("""
            SELECT id, department_id, name, phone, email, COALESCE(active,false) AS active, version
            FROM edu.organization_contact WHERE organization_id=#{org} AND id=#{id}
            """)
    Contact contact(@Param("org") UUID org, @Param("id") UUID id);

    @Insert("""
            INSERT INTO edu.organization_contact(id,organization_id,department_id,name,phone,email,active,updated_by,updated_at)
            VALUES (#{c.id},#{org},#{c.departmentId},#{c.name},#{c.phone},#{c.email},true,#{actor},now())
            ON CONFLICT (id) DO NOTHING
            """)
    int addContact(@Param("org") UUID org, @Param("c") Contact value, @Param("actor") UUID actor);

    @Update("""
            UPDATE edu.organization_contact SET name=#{c.name}, department_id=#{c.departmentId}, phone=#{c.phone},
                email=#{c.email}, active=#{c.active}, version=version+1, updated_at=now(), updated_by=#{actor}
            WHERE organization_id=#{org} AND id=#{c.id} AND version=#{c.version}
            """)
    int editContact(@Param("org") UUID org, @Param("c") Contact value, @Param("actor") UUID actor);
}
