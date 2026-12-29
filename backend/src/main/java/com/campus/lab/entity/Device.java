package com.campus.lab.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/**
 * 设备台账（表 device）：实验室下的资产 + 故障报修状态。
 *
 * 与 Lab 是「多对一」关系，但这里只存 {@code labId} 裸外键、不写 @ManyToOne：
 * 列表页要一次取多台设备并拼上实验室名，用 id 由服务层批量查 Lab 再组装，
 * 既避免懒加载在序列化时触发额外 SQL，也避免 N+1。
 * 库里有真实外键 fk_device_lab，删实验室前服务层会先 count（否则 DB 会直接报错）。
 */
@Entity
@Table(name = "device", indexes = {
        // 按实验室查设备列表、统计某实验室设备数、删实验室前的占用检查
        @Index(name = "idx_device_lab", columnList = "lab_id"),
        // 大屏「设备状态分布」的 group by status，以及按状态筛选设备
        @Index(name = "idx_device_status", columnList = "status")
})
public class Device {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 所属实验室 id（外键 lab.id）；设备不跨实验室调拨，改归属即改这一列。 */
    @Column(nullable = false)
    private Long labId;

    /** 设备名称，≤60 字符。 */
    @Column(nullable = false, length = 60)
    private String name;

    /** 型号，选填。 */
    private String model;

    /** NORMAL / FAULTY / REPAIRING / SCRAPPED */
    @Column(nullable = false, length = 20)
    private String status = "NORMAL";

    /** 购置日期，存字符串（yyyy-MM-dd）而非 LocalDate：只是台账展示，不参与任何日期计算。 */
    private String purchaseDate;

    /** 购置价格（元），选填；用 Double 仅为展示，不做金额运算。 */
    private Double price;

    /** 备注，≤300 字符。 */
    @Column(length = 300)
    private String remark;

    /** 故障描述，≤500 字符；由学生/管理员报修时填写，修复后保留作为历史记录。 */
    @Column(length = 500)
    private String faultDesc;

    /** 报修人姓名（Auths.userName 写入），不是用户 id，避免用户删号后无法展示。 */
    private String reportBy;

    /** 报修时间。 */
    private LocalDateTime reportAt;

    /** 建档时间，实体默认值写入。 */
    private LocalDateTime createdAt = LocalDateTime.now();

    public Device() {
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getLabId() {
        return labId;
    }

    public void setLabId(Long labId) {
        this.labId = labId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getModel() {
        return model;
    }

    public void setModel(String model) {
        this.model = model;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getPurchaseDate() {
        return purchaseDate;
    }

    public void setPurchaseDate(String purchaseDate) {
        this.purchaseDate = purchaseDate;
    }

    public Double getPrice() {
        return price;
    }

    public void setPrice(Double price) {
        this.price = price;
    }

    public String getRemark() {
        return remark;
    }

    public void setRemark(String remark) {
        this.remark = remark;
    }

    public String getFaultDesc() {
        return faultDesc;
    }

    public void setFaultDesc(String faultDesc) {
        this.faultDesc = faultDesc;
    }

    public String getReportBy() {
        return reportBy;
    }

    public void setReportBy(String reportBy) {
        this.reportBy = reportBy;
    }

    public LocalDateTime getReportAt() {
        return reportAt;
    }

    public void setReportAt(LocalDateTime reportAt) {
        this.reportAt = reportAt;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
