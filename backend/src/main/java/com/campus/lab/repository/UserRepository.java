package com.campus.lab.repository;

import com.campus.lab.entity.User;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Optional;

@Mapper
public interface UserRepository {
    Optional<User> findById(Long id);

    long count();

    int insert(User value);

    int update(User value);

    boolean existsById(Long id);

    int deleteById(Long id);

    List<User> findAll();

    Optional<User> findByUsername(String username);

    long countByActiveTrue();

    List<User> findByNameContainingIgnoreCaseOrUsernameContainingIgnoreCase(
            @Param("name") String name,
            @Param("username") String username);
}
