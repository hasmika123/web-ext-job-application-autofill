package com.dossier.api.service.ent.licenses;

import com.dossier.api.domain.ent.OrgRoleDefinition;
import com.dossier.api.domain.ent.billing.LicenseQuote;
import com.dossier.api.domain.ent.billing.OrgModuleLicense;
import com.dossier.api.domain.ent.billing.Product;
import com.dossier.api.repository.catalog.ProductRepository;
import com.dossier.api.repository.ent.OrgMemberRoleRepository;
import com.dossier.api.repository.ent.billing.LicenseQuoteRepository;
import com.dossier.api.repository.ent.billing.OrgModuleLicenseRepository;
import com.dossier.api.service.ent.consultants.ConsultantAccess;
import com.dossier.api.service.org.OrgException;
import com.dossier.api.service.org.OrgMembership;
import com.dossier.api.service.org.OrgNotFoundException;
import com.dossier.api.service.settings.EnterpriseSettingKeys;
import com.dossier.api.service.settings.SettingsService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Organization-level module licensing (X5.11). Restricted modules are priced
 * and confirmed through the shared {@link LicenseQuote} lifecycle; they never
 * consume a consultant license. PER_ROLE quantities are derived from active
 * role rows and are checked again when a role grant applies its quote.
 */
@Service
@Transactional
public class OrgModuleService {

    public static final String QUOTE_KIND = "ORG_MODULE";
    public static final String VIEW = "billing.view";
    public static final String MANAGE = "billing.manage";
    public static final String MODULE_QUOTE_REQUIRED = "MODULE_QUOTE_REQUIRED";

    public record ModuleRow(
        Long id,
        String moduleKey,
        String name,
        String productCode,
        String quantityBasis,
        String roleKey,
        int quantity,
        String status,
        Long unitMonthlyMinor,
        Long recurringMonthlyMinor,
        Instant startsAt,
        Instant endsAt,
        Integer pendingQuantity
    ) {}

    /** A null quantity means "derive the current PER_ROLE count"; FLAT defaults to one. */
    public record QuoteRequest(String moduleKey, Integer quantity) {}

    public record Confirmation(ModuleRow module) {}

    public record RoleQuantityChange(String moduleKey, int targetQuantity) {}

    private final ProductRepository products;
    private final OrgModuleLicenseRepository licenses;
    private final LicenseQuoteRepository quotes;
    private final OrgMemberRoleRepository memberRoles;
    private final OrgLicenseService orgLicenses;
    private final ConsultantAccess access;
    private final SettingsService settings;
    private final ObjectMapper json;
    private Clock clock = Clock.systemUTC();

    public OrgModuleService(
        ProductRepository products,
        OrgModuleLicenseRepository licenses,
        LicenseQuoteRepository quotes,
        OrgMemberRoleRepository memberRoles,
        OrgLicenseService orgLicenses,
        ConsultantAccess access,
        SettingsService settings,
        ObjectMapper json
    ) {
        this.products = products;
        this.licenses = licenses;
        this.quotes = quotes;
        this.memberRoles = memberRoles;
        this.orgLicenses = orgLicenses;
        this.access = access;
        this.settings = settings;
        this.json = json;
    }

    void setClock(Clock clock) {
        this.clock = clock;
    }

    private Instant now() {
        return Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    @Transactional(readOnly = true)
    public List<ModuleRow> list(OrgMembership me) {
        access.require(me, VIEW);
        Instant now = now();
        OrgLicenseService.Prices prices = orgLicenses.prices(me.orgId());
        List<ModuleRow> out = new ArrayList<>();
        for (Product product : moduleProducts()) {
            OrgModuleLicense current = current(me.orgId(), product.getFeatureKey(), now).orElse(null);
            out.add(row(me.orgId(), product, current, prices.of(product.getId()), now));
        }
        return out;
    }

    public LicenseQuoteService.Quote quote(OrgMembership me, QuoteRequest request) {
        access.require(me, MANAGE);
        access.requireWritable(me, MANAGE);
        if (request == null || request.moduleKey() == null || request.moduleKey().isBlank()) throw OrgException.invalid("moduleKey", "is required");
        Product product = product(request.moduleKey());
        Instant now = now();
        OrgLicenseService.Prices prices = orgLicenses.prices(me.orgId());
        Long unit = prices.of(product.getId());
        Long priceId = prices.idOf(product.getId());
        if (unit == null || priceId == null) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "MODULE_PRICE_NOT_SET: This module has no active organization price.");

        int target = requestedQuantity(product, me.orgId(), request.quantity());
        Plan plan = plan(me.orgId(), product, target, unit, priceId, now);
        if (plan.currentQuantity() == target) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "NO_CHANGE: The module already has this quantity.");

        LicenseQuote q = new LicenseQuote();
        q.setOrgId(me.orgId());
        q.setQuoteKind(QUOTE_KIND);
        q.setModuleKey(product.getFeatureKey());
        q.setModuleQuantity(target);
        q.setStatus("OPEN");
        q.setRequestJson(write(new QuoteRequest(product.getFeatureKey(), target)));
        q.setLinesJson(write(plan.lines()));
        q.setTotalsJson(write(plan.totals()));
        q.setInputsHash(plan.hash());
        q.setCurrency(prices.currency());
        q.setCreatedByMemberId(me.memberId());
        q.setCreatedAt(now);
        q.setExpiresAt(now.plus(Duration.ofMinutes(Math.max(1, settings.getInt(EnterpriseSettingKeys.QUOTE_TTL_MINUTES)))));
        q = quotes.saveAndFlush(q);
        return dto(q, product.getName(), plan.lines(), plan.totals(), now);
    }

    @Transactional(readOnly = true)
    public LicenseQuoteService.Quote getQuote(OrgMembership me, LicenseQuote q) {
        access.require(me, MANAGE);
        if (!QUOTE_KIND.equals(q.getQuoteKind())) throw new IllegalArgumentException("not an organization module quote");
        Product product = product(q.getModuleKey());
        Plan plan = plan(me.orgId(), product, q.getModuleQuantity(), orgLicenses.prices(me.orgId()).of(product.getId()), orgLicenses.prices(me.orgId()).idOf(product.getId()), now());
        return dto(q, product.getName(), plan.lines(), plan.totals(), now());
    }

    /** Used by the shared confirmation endpoint after it performs status and expiry checks. */
    public Confirmation confirmQuote(OrgMembership me, LicenseQuote q) {
        Product product = product(q.getModuleKey());
        OrgLicenseService.Prices prices = orgLicenses.prices(me.orgId());
        Plan plan = plan(me.orgId(), product, q.getModuleQuantity(), prices.of(product.getId()), prices.idOf(product.getId()), now());
        if (!Objects.equals(plan.hash(), q.getInputsHash())) throw OrgLicenseService.conflict("QUOTE_STALE", "The module quantity or price changed since this quote. Review the change again.");
        OrgModuleLicense applied = apply(me.orgId(), product, q.getModuleQuantity(), prices.idOf(product.getId()), me.memberId(), now());
        return new Confirmation(row(me.orgId(), product, applied, prices.of(product.getId()), now()));
    }

    /**
     * Role writes call this inside their transaction. The open module quote is
     * re-priced and applied before the role rows are written, so a failed role
     * write rolls the module change back with it.
     */
    public Confirmation confirmForRole(OrgMembership me, Long quoteId, String expectedModuleKey, int expectedQuantity) {
        if (quoteId == null) throw moduleQuoteRequired(expectedModuleKey);
        LicenseQuote q = quotes.findByOrgIdAndId(me.orgId(), quoteId).orElseThrow(() -> moduleQuoteRequired(expectedModuleKey));
        if (!QUOTE_KIND.equals(q.getQuoteKind()) || !Objects.equals(expectedModuleKey, q.getModuleKey()) || !Objects.equals(expectedQuantity, q.getModuleQuantity())) {
            throw moduleQuoteRequired(expectedModuleKey);
        }
        Instant now = now();
        if (!"OPEN".equals(q.getStatus()) || q.getExpiresAt() == null || !now.isBefore(q.getExpiresAt())) throw moduleQuoteRequired(expectedModuleKey);
        Confirmation done = confirmQuote(me, q);
        q.setStatus("CONFIRMED");
        q.setConfirmedAt(now);
        quotes.save(q);
        return done;
    }

    public boolean isModuleQuote(OrgMembership me, Long quoteId) {
        return quoteId != null && quotes.findByOrgIdAndId(me.orgId(), quoteId).map(q -> QUOTE_KIND.equals(q.getQuoteKind())).orElse(false);
    }

    /** The paid PER_ROLE module deltas caused by replacing one member's roles. */
    @Transactional(readOnly = true)
    public List<RoleQuantityChange> roleQuantityChanges(Long orgId, List<OrgRoleDefinition> currentRoles, List<OrgRoleDefinition> newRoles) {
        Map<String, Boolean> before = roleKeys(currentRoles);
        Map<String, Boolean> after = roleKeys(newRoles);
        List<RoleQuantityChange> out = new ArrayList<>();
        OrgLicenseService.Prices prices = orgLicenses.prices(orgId);
        for (Product product : moduleProducts()) {
            if (!"PER_ROLE".equals(product.getQuantityBasis()) || product.getRoleKey() == null) continue;
            boolean was = before.containsKey(product.getRoleKey());
            boolean is = after.containsKey(product.getRoleKey());
            if (was == is) continue;
            if (prices.of(product.getId()) == null || prices.idOf(product.getId()) == null) continue; // free-by-flag until a price is published
            long count = memberRoles.countActiveSeatsWithRoleKey(orgId, product.getRoleKey());
            int target = Math.toIntExact(count + (is ? 1 : 0) - (was ? 1 : 0));
            out.add(new RoleQuantityChange(product.getFeatureKey(), Math.max(0, target)));
        }
        return out;
    }

    private Plan plan(Long orgId, Product product, int target, Long unit, Long priceId, Instant now) {
        if (unit == null || priceId == null) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "MODULE_PRICE_NOT_SET: This module has no active organization price.");
        int current = current(orgId, product.getFeatureKey(), now).map(x -> Math.max(0, x.getQuantity())).orElse(0);
        Optional<OrgLicenseService.Period> period = orgLicenses.period(orgId, now);
        String hash = sha256(
            orgId + "|" + product.getFeatureKey() + "|" + priceId + "|" + current + "|" + target + "|" +
            period.map(p -> p.start() + ".." + p.end()).orElse("no-period")
        );
        long currentMonthly = unit * (long) current;
        long proposedMonthly = unit * (long) target;
        long delta = proposedMonthly - currentMonthly;
        Instant effectiveAt = target < current && period.isPresent() ? period.get().end() : now;
        LicenseQuoteService.Line line = new LicenseQuoteService.Line(
            "CHANGE_QUANTITY",
            product.getFeatureKey(),
            product.getName(),
            unit,
            Math.max(0L, delta),
            effectiveAt
        );
        LicenseQuoteService.Totals totals = new LicenseQuoteService.Totals(
            currentMonthly,
            proposedMonthly,
            delta,
            Math.max(0L, delta),
            true,
            period.map(OrgLicenseService.Period::lastDay).orElse(null)
        );
        return new Plan(current, List.of(line), totals, hash);
    }

    private ModuleRow row(Long orgId, Product product, OrgModuleLicense current, Long unit, Instant now) {
        int quantity = current == null ? 0 : Math.max(0, current.getQuantity());
        OrgModuleLicense pending = pending(orgId, product.getFeatureKey(), now).orElse(null);
        return new ModuleRow(
            current == null ? null : current.getId(),
            product.getFeatureKey(),
            product.getName(),
            product.getCode(),
            product.getQuantityBasis(),
            product.getRoleKey(),
            quantity,
            current == null ? "NONE" : current.getStatus(),
            unit,
            unit == null ? null : unit * (long) quantity,
            current == null ? null : current.getStartsAt(),
            current == null ? null : current.getEndsAt(),
            pending == null ? null : Math.max(0, pending.getQuantity())
        );
    }

    private OrgModuleLicense apply(Long orgId, Product product, int target, Long priceId, Long createdByMemberId, Instant now) {
        Optional<OrgModuleLicense> existing = current(orgId, product.getFeatureKey(), now);
        if (existing.isEmpty()) {
            if (target == 0) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "NO_CHANGE: The module is not licensed.");
            OrgModuleLicense row = new OrgModuleLicense();
            row.setOrgId(orgId);
            row.setModuleKey(product.getFeatureKey());
            row.setProductId(product.getId());
            row.setPriceId(priceId);
            row.setQuantityBasis(product.getQuantityBasis());
            row.setRoleKey(product.getRoleKey());
            row.setQuantity(target);
            row.setStatus("ACTIVE");
            row.setStartsAt(now);
            row.setCreatedByMemberId(createdByMemberId);
            row.setCreatedAt(now);
            row.setUpdatedAt(now);
            return licenses.saveAndFlush(row);
        }
        OrgModuleLicense row = existing.get();
        int currentQuantity = Math.max(0, row.getQuantity());
        Optional<OrgLicenseService.Period> period = orgLicenses.period(orgId, now);
        if (target < currentQuantity && period.isPresent()) {
            cancelFutureRows(orgId, product.getFeatureKey(), now);
            Instant end = period.get().end();
            row.setStatus("CANCEL_AT_PERIOD_END");
            row.setEndsAt(end);
            row.setUpdatedAt(now);
            licenses.saveAndFlush(row);
            if (target == 0) return row;

            OrgModuleLicense scheduled = new OrgModuleLicense();
            scheduled.setOrgId(orgId);
            scheduled.setModuleKey(product.getFeatureKey());
            scheduled.setProductId(product.getId());
            scheduled.setPriceId(priceId);
            scheduled.setQuantityBasis(product.getQuantityBasis());
            scheduled.setRoleKey(product.getRoleKey());
            scheduled.setQuantity(target);
            scheduled.setStatus("ACTIVE");
            scheduled.setStartsAt(end);
            scheduled.setCreatedByMemberId(createdByMemberId);
            scheduled.setCreatedAt(now);
            scheduled.setUpdatedAt(now);
            licenses.saveAndFlush(scheduled);
            return row;
        }
        cancelFutureRows(orgId, product.getFeatureKey(), now);
        if (target == 0) {
            row.setQuantity(0);
            row.setStatus("ENDED");
            row.setEndsAt(now);
            row.setUpdatedAt(now);
            return licenses.saveAndFlush(row);
        }
        row.setProductId(product.getId());
        row.setPriceId(priceId);
        row.setQuantityBasis(product.getQuantityBasis());
        row.setRoleKey(product.getRoleKey());
        row.setQuantity(target);
        row.setStatus("ACTIVE");
        row.setEndsAt(null);
        row.setUpdatedAt(now);
        return licenses.saveAndFlush(row);
    }

    private void cancelFutureRows(Long orgId, String moduleKey, Instant now) {
        for (OrgModuleLicense future : licenses.findByOrgIdAndModuleKeyOrderByStartsAtDesc(orgId, moduleKey)) {
            if (!"ACTIVE".equals(future.getStatus()) || future.getStartsAt() == null || !future.getStartsAt().isAfter(now)) continue;
            future.setStatus("ENDED");
            future.setEndsAt(now);
            future.setUpdatedAt(now);
            licenses.save(future);
        }
    }

    private int requestedQuantity(Product product, Long orgId, Integer requested) {
        if (requested != null && requested < 0) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "quantity must be non-negative");
        int target = requested == null ? ("PER_ROLE".equals(product.getQuantityBasis()) ? (int) memberRoles.countActiveSeatsWithRoleKey(orgId, product.getRoleKey()) : 1) : requested;
        if ("FLAT".equals(product.getQuantityBasis()) && target > 1) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "FLAT modules have quantity 1");
        return target;
    }

    private Product product(String moduleKey) {
        return moduleProducts().stream().filter(p -> Objects.equals(p.getFeatureKey(), moduleKey)).findFirst().orElseThrow(OrgNotFoundException::new);
    }

    private List<Product> moduleProducts() {
        return products.findByKindOrderBySortOrderAsc("ORG_MODULE").stream().filter(p -> Boolean.TRUE.equals(p.getActive())).filter(p -> p.getFeatureKey() != null).toList();
    }

    private static Map<String, Boolean> roleKeys(List<OrgRoleDefinition> roles) {
        Map<String, Boolean> out = new java.util.LinkedHashMap<>();
        for (OrgRoleDefinition role : roles) {
            if (role.getRoleKey() != null) out.put(role.getRoleKey(), Boolean.TRUE);
            if (role.getTemplateKey() != null) out.put(role.getTemplateKey(), Boolean.TRUE);
        }
        return out;
    }

    private Optional<OrgModuleLicense> current(Long orgId, String moduleKey, Instant now) {
        return licenses.findByOrgIdAndModuleKeyOrderByStartsAtDesc(orgId, moduleKey).stream().filter(x -> List.of("ACTIVE", "CANCEL_AT_PERIOD_END").contains(x.getStatus()))
            .filter(x -> x.getStartsAt() == null || !x.getStartsAt().isAfter(now)).filter(x -> x.getEndsAt() == null || x.getEndsAt().isAfter(now)).findFirst();
    }

    private Optional<OrgModuleLicense> pending(Long orgId, String moduleKey, Instant now) {
        return licenses.findByOrgIdAndModuleKeyOrderByStartsAtDesc(orgId, moduleKey).stream()
            .filter(x -> "ACTIVE".equals(x.getStatus()) && x.getStartsAt() != null && x.getStartsAt().isAfter(now))
            .findFirst();
    }

    private LicenseQuoteService.Quote dto(LicenseQuote q, String name, List<LicenseQuoteService.Line> lines, LicenseQuoteService.Totals totals, Instant now) {
        String status = "OPEN".equals(q.getStatus()) && q.getExpiresAt() != null && !now.isBefore(q.getExpiresAt()) ? "EXPIRED" : q.getStatus();
        return new LicenseQuoteService.Quote(q.getId(), null, name, status, q.getCurrency(), lines, totals, false, q.getExpiresAt(), List.of(), List.of());
    }

    private String write(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("cannot store a module quote", e);
        }
    }

    private static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static OrgException moduleQuoteRequired(String moduleKey) {
        return OrgException.coded(409, MODULE_QUOTE_REQUIRED, "A current confirmed module quote is required before changing this role", Map.of("moduleKey", moduleKey == null ? "" : moduleKey));
    }

    private record Plan(int currentQuantity, List<LicenseQuoteService.Line> lines, LicenseQuoteService.Totals totals, String hash) {}
}
