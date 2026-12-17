-- Integration of the payments module with the biller catalog.
-- (Kept out of V3 on purpose: V3-V5 are already shared with the team and must stay byte-identical.)

-- 1) The foreign key V3 could not have yet, because biller_services only arrived with V2.
ALTER TABLE payments
    ADD CONSTRAINT fk_payments_biller_service
    FOREIGN KEY (biller_service_id) REFERENCES biller_services (id);

-- 2) Values the payment and fee code reads from system_config. SystemConfigService.updateConfig only
--    edits keys that already exist, so they must be seeded here for an admin to change them (US-24).
INSERT INTO system_config (config_key, config_value, description) VALUES
('AGENT_COMMISSION_RATE', '0.40', 'Agent commission as a share of the service fee (0.40 = 40 %)'),
('FEE_TIERED_THRESHOLD', '200.00', 'TIERED fee: bill amounts up to and including this value use the low fee'),
('FEE_TIERED_LOW', '2.00', 'TIERED fee in EGP for bill amounts up to and including the threshold'),
('FEE_TIERED_HIGH', '4.00', 'TIERED fee in EGP for bill amounts above the threshold'),
('PAYMENT_STALE_THRESHOLD_SECONDS', '300', 'Seconds without progress before the recovery sweeper acts on a payment')
ON CONFLICT (config_key) DO NOTHING;
