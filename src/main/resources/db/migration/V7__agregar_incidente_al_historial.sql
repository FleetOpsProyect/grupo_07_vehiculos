-- HU-06: el historial guarda, además del mantenimiento (source_id), el incidente que lo originó.
ALTER TABLE status_history ADD COLUMN incident_id VARCHAR(64);
