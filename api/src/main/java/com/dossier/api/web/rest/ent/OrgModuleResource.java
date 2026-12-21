package com.dossier.api.web.rest.ent;

import com.dossier.api.domain.enumeration.OrgPermission;
import com.dossier.api.service.ent.licenses.LicenseQuoteService;
import com.dossier.api.service.ent.licenses.OrgModuleService;
import com.dossier.api.service.org.OrgMembership;
import com.dossier.api.web.rest.org.OrgPermissionRequired;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Organization-level module status and quote creation (X5.11). */
@RestController
@RequestMapping("/api/orgs/{orgId}/modules")
@Tag(name = "Organization modules")
public class OrgModuleResource {

    private final OrgModuleService modules;

    public OrgModuleResource(OrgModuleService modules) {
        this.modules = modules;
    }

    @Operation(summary = "Organization modules", description = "billing.view. Restricted module rows, quantity basis and current quantity. Included modules are represented by the flag path and have no license row.")
    @GetMapping
    @OrgPermissionRequired(OrgPermission.BILLING_VIEW)
    public List<OrgModuleService.ModuleRow> list(@RequestAttribute(OrgPermissionRequired.MEMBERSHIP_ATTRIBUTE) OrgMembership me) {
        return modules.list(me);
    }

    @Operation(summary = "Price a module quantity change", description = "billing.manage. A PER_ROLE module defaults to its current active-role count. The returned quote must be confirmed before the role grant is written.")
    @PostMapping("/quotes")
    @OrgPermissionRequired(OrgPermission.BILLING_MANAGE)
    public LicenseQuoteService.Quote quote(
        @RequestAttribute(OrgPermissionRequired.MEMBERSHIP_ATTRIBUTE) OrgMembership me,
        @RequestBody OrgModuleService.QuoteRequest body
    ) {
        return modules.quote(me, body);
    }
}
