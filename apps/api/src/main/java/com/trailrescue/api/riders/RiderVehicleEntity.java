package com.trailrescue.api.riders;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "rider_vehicles")
public class RiderVehicleEntity {

	@Id
	private UUID id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "rider_id", nullable = false)
	private RiderEntity rider;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, columnDefinition = "text")
	private VehicleType type;

	private String make;
	private String model;
	@Column(name = "\"year\"")
	private Integer year;
	private String color;
	@Column(length = 500)
	private String notes;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected RiderVehicleEntity() {
	}

	public RiderVehicleEntity(UUID id, RiderEntity rider, VehicleType type, String make, String model, Integer year,
			String color, String notes, Instant createdAt) {
		this.id = id;
		this.rider = rider;
		update(type, make, model, year, color, notes, createdAt);
		this.createdAt = createdAt;
	}

	public UUID getId() {
		return id;
	}

	public VehicleType getType() {
		return type;
	}

	public String getMake() {
		return make;
	}

	public String getModel() {
		return model;
	}

	public Integer getYear() {
		return year;
	}

	public String getColor() {
		return color;
	}

	public String getNotes() {
		return notes;
	}

	public void update(VehicleType type, String make, String model, Integer year, String color, String notes,
			Instant updatedAt) {
		this.type = type;
		this.make = trimToNull(make);
		this.model = trimToNull(model);
		this.year = year;
		this.color = trimToNull(color);
		this.notes = trimToNull(notes);
		this.updatedAt = updatedAt;
	}

	private static String trimToNull(String value) {
		return value == null || value.isBlank() ? null : value.trim();
	}
}
