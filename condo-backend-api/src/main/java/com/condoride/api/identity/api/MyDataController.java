package com.condoride.api.identity.api;

import java.nio.charset.StandardCharsets;

import com.condoride.api.identity.application.AccountClosures;
import com.condoride.api.identity.application.AccountClosures.Closed;
import com.condoride.api.identity.application.AccountClosures.Consequences;
import com.condoride.api.identity.application.DataCopies;
import com.condoride.api.platform.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** A copy of one's own data, and leaving (API specification §2.1). */
@Tag(name = "Me")
@RestController
@RequestMapping("/v1/me")
class MyDataController {

	private static final MediaType HTML = new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8);

	private final DataCopies copies;

	private final AccountClosures closures;

	MyDataController(DataCopies copies, AccountClosures closures) {
		this.copies = copies;
		this.closures = closures;
	}

	@Operation(operationId = "exportMyData",
			summary = "Everything Condo Ride knows about me, as an HTML page in the language of my account")
	@ApiResponse(responseCode = "200", description = "The page",
			content = @Content(mediaType = "text/html", schema = @Schema(type = "string")))
	@PostMapping("/data-export")
	ResponseEntity<byte[]> copy() {
		DataCopies.Page page = copies.make(CurrentUser.id());
		return ResponseEntity.ok()
			.cacheControl(CacheControl.noStore())
			.contentType(HTML)
			.header(HttpHeaders.CONTENT_DISPOSITION,
					ContentDisposition.attachment().filename(page.fileName()).build().toString())
			.body(page.html().getBytes(StandardCharsets.UTF_8));
	}

	@Operation(operationId = "getAccountDeletion", summary = "What deleting my account would mean now")
	@GetMapping("/deletion-request")
	ResponseEntity<Consequences> consequences() {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(closures.consequences(CurrentUser.id()));
	}

	@Operation(operationId = "deleteAccount",
			summary = "Close my account at once and delete it after some days; signing in before then keeps it")
	@PostMapping("/deletion-request")
	ResponseEntity<Closed> delete() {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(closures.close(CurrentUser.id()));
	}

}
