package dev.seatlock.repository;

import dev.seatlock.entity.Seat;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface SeatsRepository extends JpaRepository<Seat, Long> {

    List<Seat> findSeatsByEventIdOrderByIdAsc(Long eventId);
}
