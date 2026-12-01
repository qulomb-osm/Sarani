package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val name: String,
    val createdAt: Long = System.currentTimeMillis(),
    val pointCount: Int = 0,
    val totalDistanceMeters: Double = 0.0,
    val captureIntervalMeters: Float = 7.0f,
    val jpegQuality: Int = 65
)

data class ProjectSummary(
    val id: Long,
    val name: String,
    val createdAt: Long,
    val pointCount: Int,
    val totalDistanceMeters: Double,
    val captureIntervalMeters: Float,
    val jpegQuality: Int,
    val annotatedCount: Int
)
