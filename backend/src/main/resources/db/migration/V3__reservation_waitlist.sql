-- Queue order is the insert id, allocated under the slot lock.
ALTER TABLE reservation
    ADD COLUMN waiting_user BIGINT GENERATED ALWAYS AS (
        CASE WHEN status = 'WAITLISTED' THEN user_id END
    ) VIRTUAL,
    ADD UNIQUE KEY uq_waiting_user (lab_id, `date`, start_time, waiting_user),
    ADD KEY idx_slot_queue (lab_id, `date`, start_time, status, id);
