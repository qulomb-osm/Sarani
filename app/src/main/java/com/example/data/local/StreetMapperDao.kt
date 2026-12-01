package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface StreetMapperDao {

    @Query(
        """
        SELECT p.id, p.name, p.createdAt, p.pointCount, p.totalDistanceMeters,
               p.captureIntervalMeters, p.jpegQuality,
               (SELECT COUNT(*) FROM track_points tp
                WHERE tp.projectId = p.id AND TRIM(tp.noteText) != '') AS annotatedCount
        FROM projects p
        ORDER BY p.createdAt DESC
        """
    )
    fun observeProjectSummaries(): Flow<List<ProjectSummary>>

    @Query("SELECT * FROM projects WHERE id = :projectId LIMIT 1")
    fun observeProject(projectId: Long): Flow<ProjectEntity?>

    @Query("SELECT * FROM projects WHERE id = :projectId LIMIT 1")
    suspend fun getProjectById(projectId: Long): ProjectEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProject(project: ProjectEntity): Long

    @Update
    suspend fun updateProject(project: ProjectEntity)

    @Query("UPDATE projects SET name = :name WHERE id = :projectId")
    suspend fun renameProject(projectId: Long, name: String)

    @Query(
        """
        UPDATE projects
        SET pointCount = :pointCount, totalDistanceMeters = :totalDistanceMeters
        WHERE id = :projectId
        """
    )
    suspend fun updateProjectMetrics(
        projectId: Long,
        pointCount: Int,
        totalDistanceMeters: Double
    )

    @Query("DELETE FROM projects WHERE id = :projectId")
    suspend fun deleteProjectById(projectId: Long)

    @Query(
        """
        SELECT * FROM track_points
        WHERE projectId = :projectId
        ORDER BY sequenceNumber ASC
        """
    )
    fun observeTrackPoints(projectId: Long): Flow<List<TrackPointEntity>>

    @Query(
        """
        SELECT * FROM track_points
        WHERE projectId = :projectId
        ORDER BY sequenceNumber ASC
        """
    )
    suspend fun getTrackPointsOnce(projectId: Long): List<TrackPointEntity>

    @Query("SELECT * FROM track_points WHERE id = :pointId LIMIT 1")
    suspend fun getTrackPointById(pointId: Long): TrackPointEntity?

    @Query("SELECT COALESCE(MAX(sequenceNumber), 0) FROM track_points WHERE projectId = :projectId")
    suspend fun getMaxSequenceNumber(projectId: Long): Int

    @Query(
        """
        SELECT * FROM track_points
        WHERE projectId = :projectId
        ORDER BY sequenceNumber DESC
        LIMIT 1
        """
    )
    suspend fun getLastTrackPoint(projectId: Long): TrackPointEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTrackPoint(point: TrackPointEntity): Long

    @Query("UPDATE track_points SET noteText = :noteText WHERE id = :pointId")
    suspend fun updateTrackPointNote(pointId: Long, noteText: String)

    @Query("DELETE FROM track_points WHERE id = :pointId")
    suspend fun deleteTrackPointById(pointId: Long)
}
