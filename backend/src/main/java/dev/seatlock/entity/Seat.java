package dev.seatlock.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Data;

@Data
@Entity
@Table(name = "Seats")
public class Seat {
    @Id
    private Long id;
    private Long eventId;
    private String label;
}
