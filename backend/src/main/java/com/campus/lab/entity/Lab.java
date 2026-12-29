package com.campus.lab.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/**
 * 实验室（表 lab）：预约的「资源」维度，同时也是并发控制的锁对象。
 *
 * 除了展示信息，{@code capacity / openTime / closeTime / status} 直接参与预约校验：
 * 人数不能超容量、时段必须落在开放时间内、只有 OPEN 才能预约。
 * 表很小（几十行），没有额外索引，唯一约束只在 code 上；预约表通过 lab_id 反查本表。
 * 预约创建/审批会对本表的行加悲观写锁（见 LabRepository#findByIdForUpdate），
 * 因此这里不要随便加 @Version 之类的乐观锁字段，两套机制混用反而绕不清。
 */
@Entity
@Table(name = "lab")
public class Lab {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 实验室编号，唯一、≤30；管理员可改，但必须保持唯一（业务层另做校验）。 */
    @Column(nullable = false, unique = true, length = 30)
    private String code;

    /** 实验室名称，≤60 字符，列表与预约单上展示的名称。 */
    @Column(nullable = false, length = 60)
    private String name;

    /** 所在楼栋，选填；列表搜索会匹配楼栋与房间。 */
    private String building;

    /** 房间号，选填。 */
    private String room;

    /** 类别（如 计算机 / 电子），选填，仅用于展示与筛选。 */
    private String category;

    /** 容量（人）：预约人数上限，创建/审批预约时校验；默认 40，缩小容量前会检查已有预约。 */
    @Column(nullable = false)
    private Integer capacity = 40;

    /** 管理员姓名，选填，展示用（与登录账号无外键关联）。 */
    private String manager;

    /** 管理员联系电话，选填。 */
    private String phone;

    /** HH:mm */
    @Column(nullable = false, length = 10)
    private String openTime = "08:00";

    /** HH:mm */
    @Column(nullable = false, length = 10)
    private String closeTime = "22:00";

    /** OPEN / CLOSED / MAINTENANCE */
    @Column(nullable = false, length = 20)
    private String status = "OPEN";

    /** 简介，≤500 字符。 */
    @Column(length = 500)
    private String description;

    /** 主要设备说明（纯文本），≤500 字符；结构化设备台账在 device 表。 */
    @Column(length = 500)
    private String equipment;

    /** 创建时间，实体默认值写入。 */
    private LocalDateTime createdAt = LocalDateTime.now();

    public Lab() {
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getBuilding() {
        return building;
    }

    public void setBuilding(String building) {
        this.building = building;
    }

    public String getRoom() {
        return room;
    }

    public void setRoom(String room) {
        this.room = room;
    }

    public String getCategory() {
        return category;
    }

    public void setCategory(String category) {
        this.category = category;
    }

    public Integer getCapacity() {
        return capacity;
    }

    public void setCapacity(Integer capacity) {
        this.capacity = capacity;
    }

    public String getManager() {
        return manager;
    }

    public void setManager(String manager) {
        this.manager = manager;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public String getOpenTime() {
        return openTime;
    }

    public void setOpenTime(String openTime) {
        this.openTime = openTime;
    }

    public String getCloseTime() {
        return closeTime;
    }

    public void setCloseTime(String closeTime) {
        this.closeTime = closeTime;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getEquipment() {
        return equipment;
    }

    public void setEquipment(String equipment) {
        this.equipment = equipment;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
