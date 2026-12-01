package top.customizr.system.controllers;

import org.jspecify.annotations.NonNull;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import top.customizr.system.dto.*;
import top.customizr.system.model.Campaign;
import top.customizr.system.service.CampaignService;

import java.net.URI;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@RestController
@RequestMapping("campaign")
public class CampaignController {

    private CampaignService campaignService;

    public CampaignController(CampaignService campaignService) {
        this.campaignService = campaignService;
    }

    @PostMapping("/create")
    public ResponseEntity<UUID> create(@RequestBody @NonNull CreateCampaignRequest request, @AuthenticationPrincipal UserDetails userLogado) {
        Campaign created = campaignService.createCampaign(
                request.name(),
                userLogado.getUsername()
        );

        URI location = ServletUriComponentsBuilder
                .fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(created.getId())
                .toUri();

        return ResponseEntity.status(200).body(created.getId());
    }

    @PatchMapping("/update/{id}")
    public ResponseEntity<ErrorResponse> update(@PathVariable UUID id, @RequestBody UpdateCampaignRequest request,
                                                @AuthenticationPrincipal UserDetails loggedUser) {
        campaignService.updateCampaign(request, id, loggedUser);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable UUID id, @AuthenticationPrincipal UserDetails loggedUser) {
        campaignService.deleteCampaign(id, loggedUser);
        return ResponseEntity.noContent().build();  // 204
    }

    @GetMapping("/")
    public List<Campaign> allUserCampaigns(@AuthenticationPrincipal UserDetails loggedUser) {
        return campaignService.allUserCampaigns(loggedUser);
    }

    @GetMapping("/{code}")
    public Optional<Campaign> readCampaign(@PathVariable String code, @AuthenticationPrincipal UserDetails loggedUser) {
        return campaignService.readCampaign(code, loggedUser);
    }

    @PostMapping("/addSource")
    public ResponseEntity<Void> addSource(@RequestBody AddSourceRequest request, @AuthenticationPrincipal UserDetails loggedUser) {
        campaignService.addSource(request, loggedUser);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/invite")
    public ResponseEntity<String> inviteUser(@RequestBody @NonNull InviteRequest request, @AuthenticationPrincipal UserDetails userLogado) {
        String response = campaignService.invite(request.campaignId(), request.role(), userLogado, request.username());

        return ResponseEntity.status(200).body(response);

    }

    @GetMapping("/invites")
    public List<InviteResponse> myInvites(@AuthenticationPrincipal UserDetails loggedUser) {
        return campaignService.myInvites(loggedUser);
    }

    @PostMapping("/decline-invite")
    public ResponseEntity<Void> declineInvite(@RequestBody AcceptInviteRequest request, @AuthenticationPrincipal UserDetails loggedUser) {
        campaignService.declineInvite(request.campaignId(), loggedUser);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/accept-invite")
    public ResponseEntity<String> acceptInvite(@RequestBody AcceptInviteRequest request, @AuthenticationPrincipal UserDetails loggedUser) {
        campaignService.acceptInvite(request.campaignId(), loggedUser);
        String response = "Usuário " + loggedUser.getUsername() + " aceitou o convite.";
        return ResponseEntity.status(200).body(response);
    }
}

