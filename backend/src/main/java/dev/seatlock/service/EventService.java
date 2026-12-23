package dev.seatlock.service;

import dev.seatlock.entity.Event;
import dev.seatlock.dto.SeatDto;
import dev.seatlock.exceptions.EventNotFoundException;
import dev.seatlock.exceptions.InvalidEventIdException;
import dev.seatlock.repository.EventRepository;
import dev.seatlock.repository.SeatHoldRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class EventService {

    private final EventRepository eventRepository;
    private final SeatHoldRepository seatHoldRepository;

    public List<Event> fetchEvents() {
        return eventRepository.findAll(Sort.by(Sort.Direction.ASC, "startsAt", "id"));
    }

    public List<SeatDto> fetchEventSeats(Long eventId) {
        if (eventId == null || eventId <= 0) {
            throw new InvalidEventIdException();
        }
        if (!eventRepository.existsById(eventId)) {
            throw new EventNotFoundException();
        }
        return seatHoldRepository.findInventory(eventId);
    }
}
