package iuh.fit.laven.controller;

import org.springframework.http.MediaType;
import iuh.fit.laven.model.ShipCost;
import iuh.fit.laven.service.ShipCostService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping(value = "/api", produces = MediaType.APPLICATION_JSON_VALUE)
public class ShipCostController {
    private final ShipCostService shipCostService;

    public ShipCostController(ShipCostService shipCostService) {
        this.shipCostService = shipCostService;
    }

    private volatile List<ShipCost> cachedPublicShipCosts;
    private volatile long publicShipCostsCachedAtMs;

    @GetMapping("/public/ship-costs")
    public List<ShipCost> searchPublicShipCosts(
        @RequestParam(required = false) String city,
        @RequestParam(required = false) Integer minPriceShip,
        @RequestParam(required = false) Integer maxPriceShip
    ) {
        if (city == null && minPriceShip == null && maxPriceShip == null) {
            long now = System.currentTimeMillis();
            if (cachedPublicShipCosts != null && now - publicShipCostsCachedAtMs < 120_000L) {
                return cachedPublicShipCosts;
            }
            List<ShipCost> fresh = shipCostService.search(null, null, null);
            cachedPublicShipCosts = fresh;
            publicShipCostsCachedAtMs = now;
            return fresh;
        }
        return shipCostService.search(city, minPriceShip, maxPriceShip);
    }

    @GetMapping("/public/ship-costs/{city}")
    public ShipCost getPublicShipCost(@PathVariable String city) {
        return shipCostService.findByCity(city);
    }

    @GetMapping("/staff/ship-costs")
    public List<ShipCost> getShipCosts(
        @RequestParam(required = false) String city,
        @RequestParam(required = false) Integer minPriceShip,
        @RequestParam(required = false) Integer maxPriceShip
    ) {
        return shipCostService.search(city, minPriceShip, maxPriceShip);
    }

    @GetMapping("/staff/ship-costs/{shipCostId}")
    public ShipCost getShipCost(@PathVariable int shipCostId) {
        return shipCostService.findById(shipCostId);
    }

    @PostMapping("/staff/ship-costs")
    public ShipCost createShipCost(@Valid @RequestBody ShipCost shipCost) {
        ShipCost created = shipCostService.create(shipCost);
        cachedPublicShipCosts = null;
        return created;
    }

    @PutMapping("/staff/ship-costs/{shipCostId}")
    public ShipCost updateShipCost(
        @PathVariable int shipCostId,
        @Valid @RequestBody ShipCost shipCost
    ) {
        ShipCost updated = shipCostService.update(shipCostId, shipCost);
        cachedPublicShipCosts = null;
        return updated;
    }
}
