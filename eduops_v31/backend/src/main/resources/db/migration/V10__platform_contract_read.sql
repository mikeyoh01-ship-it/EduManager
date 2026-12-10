GRANT SELECT (id, organization_id, product_id, business_year, service_name, start_date,
    end_date, status, settlement_status, revenue) ON TABLE edu.platform_contract TO edu_app;
GRANT SELECT (id, name) ON TABLE edu.platform_product TO edu_app;

CREATE INDEX platform_contract_list_idx
    ON edu.platform_contract (business_year DESC, start_date DESC NULLS LAST, id);
CREATE INDEX platform_contract_organization_idx ON edu.platform_contract (organization_id);
