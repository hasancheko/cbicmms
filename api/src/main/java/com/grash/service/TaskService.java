package com.grash.service;

import com.grash.dto.TaskPatchDTO;
import com.grash.exception.CustomException;
import com.grash.mapper.TaskMapper;
import com.grash.model.Meter;
import com.grash.model.Reading;
import com.grash.model.Task;
import com.grash.model.User;
import com.grash.model.enums.TaskType;
import com.grash.repository.TaskRepository;
import com.grash.utils.Helper;
import com.grash.utils.Sanitizer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.EntityManager;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class TaskService {
    private final TaskRepository taskRepository;
    private final WorkOrderService workOrderService;
    private final CompanyService companyService;
    private final FileService fileService;
    private final TaskMapper taskMapper;
    @Lazy
    private final ReadingService readingService;
    private final EntityManager em;

    @Transactional
    public Task create(Task Task) {
        Sanitizer.sanitizeTask(Task);
        Task savedTask = taskRepository.saveAndFlush(Task);
        em.refresh(savedTask);
        return savedTask;
    }

    @Transactional
    public Task update(Long id, TaskPatchDTO task) {
        if (taskRepository.existsById(id)) {
            Task savedTask = taskRepository.findById(id).get();
            String previousValue = savedTask.getValue();

            Task updatedTask = taskMapper.updateTask(savedTask, task);
            Sanitizer.sanitizeTask(updatedTask);
            updatedTask = taskRepository.saveAndFlush(updatedTask);
            em.refresh(updatedTask);

            syncMeterReadingIfApplicable(updatedTask, previousValue);

            return updatedTask;
        } else throw new CustomException("Not found", HttpStatus.NOT_FOUND);
    }

    private void syncMeterReadingIfApplicable(Task task, String previousValue) {
        if (task.getTaskBase() == null || task.getTaskBase().getTaskType() != TaskType.METER) {
            return;
        }
        Meter linkedMeter = task.getTaskBase().getMeter();
        String rawValue = task.getValue();

        if (linkedMeter == null || rawValue == null || rawValue.trim().isEmpty()) {
            return;
        }
        if (rawValue.trim().equals(previousValue != null ? previousValue.trim() : null)) {
            return;
        }

        try {
            double numericValue = Double.parseDouble(rawValue.trim());
            User currentUser = Helper.getCurrentUser();
            if (currentUser == null && task.getWorkOrder() != null) {
                currentUser = task.getWorkOrder().getPrimaryUser();
            }
            if (currentUser == null) {
                log.warn("No user context available to log meter reading for task {}", task.getId());
                return;
            }

            Reading reading = new Reading();
            reading.setMeter(linkedMeter);
            reading.setValue(numericValue);
            readingService.createFromTask(reading, currentUser);
        } catch (NumberFormatException e) {
            log.warn("Invalid numeric meter reading '{}' on task {}", rawValue, task.getId());
        } catch (Exception e) {
            log.error("Failed to sync meter reading for task {}: {}", task.getId(), e.getMessage());
        }
    }

    public Collection<Task> getAll() {
        return taskRepository.findAll();
    }

    public void delete(Long id) {
        taskRepository.deleteById(id);
    }

    public Optional<Task> findById(Long id) {
        return taskRepository.findById(id);
    }

    public List<Task> findByWorkOrder(Long id) {
        return taskRepository.findByWorkOrder_IdOrderByCreatedAtAsc(id);
    }

    public List<Task> findByPreventiveMaintenance(Long id) {
        return taskRepository.findByPreventiveMaintenance_Id(id);
    }
}
