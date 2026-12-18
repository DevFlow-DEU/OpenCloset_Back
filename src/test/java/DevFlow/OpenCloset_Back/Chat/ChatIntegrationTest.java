package DevFlow.OpenCloset_Back.Chat;

import DevFlow.OpenCloset_Back.Board.Repository.BoardRepository;
import DevFlow.OpenCloset_Back.Board.entity.Board;
import DevFlow.OpenCloset_Back.Board.Service.BoardService;
import DevFlow.OpenCloset_Back.Chat.ChatMessage.Repository.ChatMessageRepository;
import DevFlow.OpenCloset_Back.Chat.ChatRoom.Repository.ChatRoomRepository;
import DevFlow.OpenCloset_Back.Chat.Controller.ChatMessageHandler;
import DevFlow.OpenCloset_Back.Chat.Service.ChatService;
import DevFlow.OpenCloset_Back.Chat.dto.res.ChatMessageResponseDto;
import DevFlow.OpenCloset_Back.Chat.dto.res.ChatRoomResponseDto;
import DevFlow.OpenCloset_Back.Login.Jwt_Util.JwtUtil;
import DevFlow.OpenCloset_Back.User.User_Repository.UserRepository;
import DevFlow.OpenCloset_Back.User.entity.User;
import com.fasterxml.jackson.databind.ObjectMapper;
import DevFlow.OpenCloset_Back.Rental.Repository.RentalHistoryRepository;
import DevFlow.OpenCloset_Back.User.User_Service.UserService;
import DevFlow.OpenCloset_Back.Wishlist.Entity.Wishlist;
import DevFlow.OpenCloset_Back.Wishlist.Repository.WishlistRepository;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.*;
import org.springframework.messaging.*;
import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.simp.broker.SimpleBrokerMessageHandler;
import org.springframework.messaging.simp.stomp.*;
import org.springframework.messaging.support.ExecutorChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;
import org.springframework.web.socket.sockjs.client.SockJsClient;
import org.springframework.web.socket.sockjs.client.WebSocketTransport;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

import java.lang.reflect.Type;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.*;
import DevFlow.OpenCloset_Back.Chat.ChatMessage.Entity.ChatMessage;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.*;

// Explicit loopback addresses prevent these fixture tests from writing to a remote DB/Redis.
@ActiveProfiles("local")
@Import(ChatIntegrationTest.SubscriptionTestConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:mariadb://127.0.0.1:${DB_PORT:13306}/OpenCloset?sslMode=disable",
        "spring.data.redis.host=127.0.0.1"
})
class ChatIntegrationTest {
    @LocalServerPort int port;
    @Autowired UserRepository users;
    @Autowired BoardRepository boards;
    @Autowired ChatRoomRepository rooms;
    @Autowired ChatMessageRepository messages;
    @Autowired ChatService chat;
    @Autowired BoardService boardService;
    @Autowired RentalHistoryRepository histories;
    @Autowired UserService userService;
    @Autowired BCryptPasswordEncoder encoder;
    @Autowired WishlistRepository wishes;
    @Autowired ObjectMapper mapper;
    @Autowired TestRestTemplate rest;
    @Autowired PlatformTransactionManager transactions;
    @Autowired SubscriptionBarrier subscriptionBarrier;
    private final List<WebSocketStompClient> clients = new ArrayList<>();
    private final List<StompSession> sessions = new ArrayList<>();
    private User seller;
    private User wearer;
    private User outsider;
    private Board board;
    private Long roomId;
    static class SubscriptionBarrier implements ExecutorChannelInterceptor {
        final Map<String, CompletableFuture<Void>> subscriptions = new ConcurrentHashMap<>();

        @Override
        public void afterMessageHandled(Message<?> message, MessageChannel channel, MessageHandler handler, Exception ex) {
            var headers = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
            if (handler instanceof SimpleBrokerMessageHandler && headers != null
                    && headers.getCommand() == StompCommand.SUBSCRIBE) {
                var ready = subscriptions.get(headers.getSubscriptionId());
                if (ready != null) {
                    if (ex == null) ready.complete(null);
                    else ready.completeExceptionally(ex);
                }
            }
        }
    }

    @TestConfiguration
    static class SubscriptionTestConfiguration implements WebSocketMessageBrokerConfigurer {
        @Bean
        SubscriptionBarrier subscriptionBarrier() { return new SubscriptionBarrier(); }

        @Override
        public void configureClientInboundChannel(ChannelRegistration registration) {
            registration.interceptors(subscriptionBarrier());
        }
    }

    @BeforeEach
    void setUp() {
        subscriptionBarrier.subscriptions.clear();
        String suffix = UUID.randomUUID().toString();
        seller = createUser("seller", suffix);
        wearer = createUser("wearer", suffix);
        outsider = createUser("outsider", suffix);
        board = new Board();
        board.setSeller(seller);
        board.setTitle("chat-test-" + suffix);
        board.setDescription("local integration fixture");
        board.setSize("M");
        board.setSex("공용");
        board.setLatitude(37.0);
        board.setLongitude(127.0);
        board.setPrice(1000L);
        board.setStartDate(LocalDate.now());
        board.setEndDate(LocalDate.now().plusDays(1));
        board.setCategory("top");
        board.setStatus("대여가능");
        board = boards.saveAndFlush(board);
        roomId = chat.createRoom(board.getId(), wearer).getRoomId();
    }

    @AfterEach
    void cleanUp() {
        sessions.forEach(session -> { if (session.isConnected()) session.disconnect(); });
        clients.forEach(WebSocketStompClient::stop);
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            if (board != null && board.getId() != null) {
                histories.deleteById(board.getId());
                wishes.deleteByBoardId(board.getId());
                var fixtureRooms = rooms.findByBoardId(board.getId());
                messages.deleteByChatRoomIn(fixtureRooms);
                rooms.deleteAll(fixtureRooms);
                rooms.flush();
                boards.deleteById(board.getId());
                boards.flush();
            }
            for (User user : new User[]{seller, wearer, outsider}) {
                if (user != null) users.deleteById(user.getId());
            }
        });
    }

    @Test
    void roomListSeparatesEmptyRoomsAndBreaksTimestampTiesById() {
        var empty = chat.createRoom(board.getId(), outsider);
        var room = rooms.findById(roomId).orElseThrow();
        var first = new ChatMessage(room, wearer, "first");
        var second = new ChatMessage(room, seller, "second");
        second.setSentAt(first.getSentAt());
        messages.saveAllAndFlush(List.of(first, second));
        var mine = chat.getMyRooms(seller);
        assertThat(mine).hasSize(2);
        var other = mine.stream().filter(r -> r.getRoomId().equals(empty.getRoomId())).findFirst().orElseThrow();
        assertThat(other.getUnreadCount()).isZero();
        assertThat(other.getLastMessage()).isNull();
        assertThat(myRoom(seller).getLastMessage()).isEqualTo("second");
        assertThat(myRoom(seller).getUnreadCount()).isOne();
        assertThat(chat.getMyRooms(outsider)).hasSize(1);
    }

    @Test
    void twoUsersReceiveExactlyOneMessageWithAuthenticatedSenderAndReadStatePersists() throws Exception {
        Connected owner = connect(seller, false);
        Connected renter = connect(wearer, false);
        var ownerMessages = subscribe(owner.session(), topic(), ChatMessageResponseDto.class);
        var renterMessages = subscribe(renter.session(), topic(), ChatMessageResponseDto.class);
        renter.session().send("/app/chat/send", Map.of("roomId", roomId, "senderId", seller.getId(), "message", "안녕하세요 😀"));

        ChatMessageResponseDto received = ownerMessages.poll(5, TimeUnit.SECONDS);
        assertThat(received).isNotNull();
        assertThat(received.getSenderId()).isEqualTo(wearer.getId());
        assertThat(received.getMessage()).isEqualTo("안녕하세요 😀");
        assertThat(received.getSentAt()).isNotNull();
        assertThat(renterMessages.poll(5, TimeUnit.SECONDS)).extracting(ChatMessageResponseDto::getMessageId)
                .isEqualTo(received.getMessageId());
        assertThat(ownerMessages.poll(500, TimeUnit.MILLISECONDS)).isNull();
        assertThat(renterMessages.poll(500, TimeUnit.MILLISECONDS)).isNull();
        assertThat(chat.getMessages(roomId, wearer)).hasSize(1);
        assertThat(myRoom(seller).getUnreadCount()).isEqualTo(1);
        assertThat(myRoom(wearer).getUnreadCount()).isZero();
        chat.markAsRead(roomId, seller);
        assertThat(myRoom(seller).getUnreadCount()).isZero();
        assertThat(chat.getMessages(roomId, seller).get(0).getIsRead()).isTrue();
    }

    @Test
    void sockJsConnectionAlsoUsesJwtAndReceivesMessages() throws Exception {
        Connected renter = connect(wearer, true);
        var received = subscribe(renter.session(), topic(), ChatMessageResponseDto.class);
        renter.session().send("/app/chat/send", Map.of("roomId", roomId, "message", "SockJS 테스트"));
        assertThat(received.poll(5, TimeUnit.SECONDS)).extracting(ChatMessageResponseDto::getMessage)
                .isEqualTo("SockJS 테스트");
    }

    @Test
    void consecutiveMessagesFromOneSessionKeepTheirOrderAndSupport1000Characters() throws Exception {
        Connected renter = connect(wearer, false);
        var received = subscribe(renter.session(), topic(), ChatMessageResponseDto.class);
        List<String> contents = List.of("첫 번째", "두 번째", "가".repeat(1000));
        for (String content : contents) {
            renter.session().send("/app/chat/send", Map.of("roomId", roomId, "message", content));
        }
        for (String expected : contents) {
            assertThat(received.poll(5, TimeUnit.SECONDS)).extracting(ChatMessageResponseDto::getMessage)
                    .isEqualTo(expected);
        }
        assertThat(chat.getMessages(roomId, wearer)).extracting(ChatMessageResponseDto::getMessage)
                .containsExactlyElementsOf(contents);
    }

    @Test
    void httpHistoryRejectsAnonymousAndNonParticipant() {
        String path = "/chat/room/" + roomId + "/messages";
        assertThat(rest.getForEntity(path, String.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(JwtUtil.generateToken(outsider.getEmail(), "ROLE_USER"));
        assertThat(rest.exchange(path, HttpMethod.GET, new HttpEntity<>(headers), String.class).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        headers.setBearerAuth(JwtUtil.generateToken(wearer.getEmail(), "ROLE_USER"));
        assertThat(rest.exchange(path, HttpMethod.GET, new HttpEntity<>(headers), String.class).getStatusCode())
                .isEqualTo(HttpStatus.OK);
    }

    @Test
    void outsiderCannotSubscribeAndParticipantCannotBypassPersistenceThroughBroker() throws Exception {
        Connected stranger = connect(outsider, false);
        stranger.session().subscribe(topic(), new QueueHandler<>(ChatMessageResponseDto.class, new LinkedBlockingQueue<>()));
        assertThat(stranger.errors().poll(5, TimeUnit.SECONDS)).isNotNull();
        Connected renter = connect(wearer, false);
        renter.session().send(topic(), Map.of("message", "bypass attempt"));
        assertThat(renter.errors().poll(5, TimeUnit.SECONDS)).isNotNull();
        assertThat(chat.getMessages(roomId, wearer)).isEmpty();
    }

    @Test
    void blankMessageReturnsPrivateErrorWithoutSaving() throws Exception {
        Connected renter = connect(wearer, false);
        var errors = subscribe(renter.session(), "/user/queue/chat/errors", ChatMessageHandler.ChatError.class);
        renter.session().send("/app/chat/send", Map.of("roomId", roomId, "message", "   "));
        assertThat(errors.poll(5, TimeUnit.SECONDS)).extracting(ChatMessageHandler.ChatError::code)
                .isEqualTo("INVALID_MESSAGE");
        assertThat(chat.getMessages(roomId, wearer)).isEmpty();
    }

    @Test
    void rolledBackMessageIsNeitherPersistedNorBroadcast() throws Exception {
        Connected renter = connect(wearer, false);
        var received = subscribe(renter.session(), topic(), ChatMessageResponseDto.class);
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            chat.sendMessage(roomId, wearer.getEmail(), "rollback");
            status.setRollbackOnly();
        });
        assertThat(chat.getMessages(roomId, wearer)).isEmpty();
        assertThat(received.poll(750, TimeUnit.MILLISECONDS)).isNull();
    }

    @Test
    void concurrentRoomRequestsReturnOneRoomAndOnlyChatParticipantCanBeConfirmed() throws Exception {
        rooms.deleteById(roomId);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Callable<Long> create = () -> { start.await(); return chat.createRoom(board.getId(), wearer).getRoomId(); };
            Future<Long> first = executor.submit(create);
            Future<Long> second = executor.submit(create);
            start.countDown();
            roomId = first.get(10, TimeUnit.SECONDS);
            assertThat(second.get(10, TimeUnit.SECONDS)).isEqualTo(roomId);
            assertThat(rooms.findByBoardId(board.getId())).hasSize(1);
        } finally {
            executor.shutdownNow();
        }
        assertThatThrownBy(() -> chat.confirmDeal(board.getId(), outsider.getId(), seller))
                .isInstanceOf(IllegalArgumentException.class);
        chat.confirmDeal(board.getId(), wearer.getId(), seller);
        var confirmed = boards.findById(board.getId()).orElseThrow();
        assertThat(confirmed.getStatus()).isEqualTo("예약중");
        assertThat(confirmed.getBuyer().getId()).isEqualTo(wearer.getId());
    }

    @Test
    void bothReservationPathsRejectInvalidRequestsWithoutChangingBoard() {
        Long id = board.getId();
        for (boolean viaChat : List.of(true, false)) {
            assertThatIllegalArgumentException().isThrownBy(() -> reserve(viaChat, outsider, wearer.getId()));
            assertThatIllegalArgumentException().isThrownBy(() -> reserve(viaChat, seller, seller.getId()));
            assertThatIllegalArgumentException().isThrownBy(() -> reserve(viaChat, seller, null));
            assertThatIllegalArgumentException().isThrownBy(() -> reserve(viaChat, seller, outsider.getId()))
                    .withMessageContaining("채팅 참여자");
        }
        assertThatIllegalArgumentException().isThrownBy(() -> boardService.updateStatus(id, "대여중", seller, null));
        var unchanged = boards.findById(id).orElseThrow();
        assertThat(unchanged.getStatus()).isEqualTo("대여가능");
        assertThat(unchanged.getBuyer()).isNull();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void eitherReservationPathKeepsTheSameBuyerUntilReturn(boolean viaChat) {
        Long id = board.getId();
        reserve(viaChat, seller, wearer.getId());
        var reserved = boards.findById(id).orElseThrow();
        assertThat(reserved.getStatus()).isEqualTo("예약중");
        assertThat(reserved.getBuyer().getId()).isEqualTo(wearer.getId());
        assertThatIllegalArgumentException().isThrownBy(() -> boardService.updateStatus(id, "대여완료", seller, null));
        assertThatIllegalArgumentException().isThrownBy(() -> boardService.updateStatus(id, "대여중", wearer, null));
        var active = boardService.updateStatus(id, "대여중", seller, outsider.getId());
        assertThat(active.getStatus()).isEqualTo("대여중");
        assertThat(active.getBuyerId()).isEqualTo(wearer.getId());
        var returned = boardService.updateStatus(id, "대여완료", seller, null);
        assertThat(returned.getStatus()).isEqualTo("대여완료");
        assertThat(returned.getBuyerId()).isEqualTo(wearer.getId());
        assertThatIllegalArgumentException().isThrownBy(() -> reserve(!viaChat, seller, wearer.getId()));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void reservationHttpContractAndCrossPathConflict(boolean chatFirst) throws Exception {
        String confirm = "/chat/board/" + board.getId() + "/confirm/" + wearer.getId();
        String status = "/board/" + board.getId() + "/status?status="
                + URLEncoder.encode("예약중", StandardCharsets.UTF_8) + "&buyerId=";
        var client = HttpClient.newHttpClient();
        assertThat(patchAsSeller(client, status + outsider.getId()).statusCode()).isEqualTo(400);
        var success = patchAsSeller(client, chatFirst ? confirm : status + wearer.getId());
        assertThat(success.statusCode()).isEqualTo(200);
        if (chatFirst) {
            assertThat(success.body()).isEmpty();
        } else {
            var dto = mapper.readTree(success.body());
            assertThat(dto.path("status").asText()).isEqualTo("예약중");
            assertThat(dto.path("buyerId").asLong()).isEqualTo(wearer.getId());
        }
        var duplicate = patchAsSeller(client, chatFirst ? status + wearer.getId() : confirm);
        assertThat(duplicate.statusCode()).isEqualTo(400);
    }

    @Test
    void sellerCanCancelReservationOverHttpAndReserveForAnotherWearer() throws Exception {
        chat.confirmDeal(board.getId(), wearer.getId(), seller);
        Long anotherRoomId = chat.createRoom(board.getId(), outsider).getRoomId();
        String cancel = "/board/" + board.getId() + "/status?status="
                + URLEncoder.encode("대여가능", StandardCharsets.UTF_8);
        var client = HttpClient.newHttpClient();

        var response = patchAsSeller(client, cancel);
        assertThat(response.statusCode()).isEqualTo(200);
        var dto = mapper.readTree(response.body());
        assertThat(dto.path("status").asText()).isEqualTo("대여가능");
        assertThat(dto.path("buyerId").isNull()).isTrue();
        var cancelled = boards.findById(board.getId()).orElseThrow();
        assertThat(cancelled.getBuyer()).isNull();
        assertThat(cancelled.getStatus()).isEqualTo("대여가능");
        assertThat(boardService.getRenterBoards(wearer, null)).isEmpty();
        assertThat(rooms.findByBoardId(board.getId())).extracting(room -> room.getId())
                .containsExactlyInAnyOrder(roomId, anotherRoomId);
        assertThat(patchAsSeller(client, cancel).statusCode()).isEqualTo(400);

        chat.confirmDeal(board.getId(), outsider.getId(), seller);
        var rebooked = boards.findById(board.getId()).orElseThrow();
        assertThat(rebooked.getStatus()).isEqualTo("예약중");
        assertThat(rebooked.getBuyer().getId()).isEqualTo(outsider.getId());
    }

    @Test
    void onlySellerCanCancelAndOnlyBeforeRentalStarts() {
        Long id = board.getId();
        assertThatIllegalArgumentException().isThrownBy(() -> boardService.updateStatus(id, "대여가능", seller, null));
        chat.confirmDeal(id, wearer.getId(), seller);
        for (User actor : List.of(wearer, outsider)) {
            assertThatIllegalArgumentException().isThrownBy(() -> boardService.updateStatus(id, "대여가능", actor, null));
        }
        for (String status : List.of("대여중", "대여완료")) {
            boardService.updateStatus(id, status, seller, null);
            assertThatIllegalArgumentException().isThrownBy(() -> boardService.updateStatus(id, "대여가능", seller, null));
            var persisted = boards.findById(id).orElseThrow();
            assertThat(persisted.getStatus()).isEqualTo(status);
            assertThat(persisted.getBuyer().getId()).isEqualTo(wearer.getId());
        }
    }

    @Test
    void cancellationAndRentalStartCannotBothSucceed() throws Exception {
        Long id = board.getId();
        chat.confirmDeal(id, wearer.getId(), seller);
        var start = new CyclicBarrier(2);
        var executor = Executors.newFixedThreadPool(2);
        try {
            List<Future<String>> results = new ArrayList<>();
            for (String target : List.of("대여가능", "대여중")) {
                results.add(executor.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    try {
                        return boardService.updateStatus(id, target, seller, null).getStatus();
                    } catch (IllegalArgumentException rejected) {
                        assertThat(rejected).hasMessageContaining("상태 전환이 불가능합니다");
                        return null;
                    }
                }));
            }
            List<String> winners = new ArrayList<>();
            for (var result : results) {
                String winner = result.get(20, TimeUnit.SECONDS);
                if (winner != null) winners.add(winner);
            }
            var persisted = boards.findById(id).orElseThrow();
            assertThat(winners).containsExactly(persisted.getStatus());
            if ("대여가능".equals(persisted.getStatus())) {
                assertThat(persisted.getBuyer()).isNull();
            } else {
                assertThat(persisted.getBuyer().getId()).isEqualTo(wearer.getId());
            }
        } finally {
            executor.shutdownNow();
            executor.awaitTermination(10, TimeUnit.SECONDS);
        }
    }

    private HttpResponse<String> patchAsSeller(HttpClient client, String path) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(10))
                .header("Authorization", "Bearer " + JwtUtil.generateToken(seller.getEmail(), "ROLE_USER"))
                .method("PATCH", HttpRequest.BodyPublishers.noBody()).build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void tenConcurrentReservationsAcrossBothPathsHaveOneWinner() throws Exception {
        chat.createRoom(board.getId(), outsider);
        int count = 10;
        var start = new CyclicBarrier(count);
        var pool = Executors.newFixedThreadPool(count);
        List<Future<Long>> results = new ArrayList<>();
        try {
            for (int i = 0; i < count; i++) {
                boolean viaChat = i % 2 == 0;
                Long buyerId = viaChat ? wearer.getId() : outsider.getId();
                results.add(pool.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    try {
                        reserve(viaChat, seller, buyerId);
                        return buyerId;
                    } catch (IllegalArgumentException rejected) {
                        assertThat(rejected).hasMessageContaining("예약중");
                        return null;
                    }
                }));
            }
            List<Long> winners = new ArrayList<>();
            for (var result : results) {
                Long winner = result.get(20, TimeUnit.SECONDS);
                if (winner != null) winners.add(winner);
            }
            var saved = boards.findById(board.getId()).orElseThrow();
            assertThat(saved.getStatus()).isEqualTo("예약중");
            assertThat(winners).containsExactly(saved.getBuyer().getId());
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(10, TimeUnit.SECONDS);
        }
    }

    private void reserve(boolean viaChat, User actor, Long buyerId) {
        if (viaChat) chat.confirmDeal(board.getId(), buyerId, actor);
        else boardService.updateStatus(board.getId(), "예약중", actor, buyerId);
    }

    private void setPassword(User member) {
        member.setPassword(encoder.encode("test-password"));
        users.saveAndFlush(member);
    }

    @Test
    void withdrawalRemovesAvailableListingAndOtherMembersWishes() {
        setPassword(seller);
        wishes.saveAndFlush(new Wishlist(outsider, board));
        userService.deleteUser(seller.getEmail(), "test-password");
        assertThat(boards.existsById(board.getId())).isFalse();
        assertThat(wishes.countByBoardId(board.getId())).isZero();
        assertThat(users.existsById(outsider.getId())).isTrue();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void withdrawalCancelsReservationAndRemovesOnlyOwnListing(boolean sellerLeaves) {
        User leaving = sellerLeaves ? seller : wearer;
        setPassword(leaving);
        chat.confirmDeal(board.getId(), wearer.getId(), seller);
        userService.deleteUser(leaving.getEmail(), "test-password");
        assertThat(users.existsById(leaving.getId())).isFalse();
        assertThat(histories.existsById(board.getId())).isFalse();
        if (sellerLeaves) {
            assertThat(boards.existsById(board.getId())).isFalse();
        } else {
            var available = boards.findById(board.getId()).orElseThrow();
            assertThat(available.getBuyer()).isNull();
            assertThat(available.getStatus()).isEqualTo("대여가능");
        }
    }

    @Test
    void activeRentalBlocksBothMembersBeforeCleanup() {
        chat.confirmDeal(board.getId(), wearer.getId(), seller);
        boardService.updateStatus(board.getId(), "대여중", seller, null);
        for (User member : List.of(seller, wearer)) {
            setPassword(member);
            assertThatIllegalArgumentException().isThrownBy(() -> userService.deleteUser(member.getEmail(), "test-password"))
                    .withMessageContaining("반납 완료");
            assertThat(users.existsById(member.getId())).isTrue();
        }
        assertThat(rooms.existsById(roomId)).isTrue();
        assertThat(boards.findById(board.getId()).orElseThrow().getStatus()).isEqualTo("대여중");
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void completedHistorySurvivesEitherWithdrawalAndIsRemovedAfterBoth(boolean sellerFirst) {
        setPassword(seller);
        setPassword(wearer);
        chat.confirmDeal(board.getId(), wearer.getId(), seller);
        boardService.updateStatus(board.getId(), "대여중", seller, null);
        boardService.updateStatus(board.getId(), "대여완료", seller, null);
        assertThat(histories.findById(board.getId()).orElseThrow().getCompletedAt()).isNotNull();
        assertThat(boardService.getRenterBoards(wearer, null)).hasSize(1);
        assertThat(boardService.getPosts(outsider, null, 100).items())
                .noneMatch(item -> item.getId().equals(board.getId()));
        User first = sellerFirst ? seller : wearer;
        User last = sellerFirst ? wearer : seller;
        userService.deleteUser(first.getEmail(), "test-password");
        var items = sellerFirst ? boardService.getRenterBoards(last, "대여완료")
                : boardService.getOwnerBoards(last, "대여완료");
        assertThat(items).hasSize(1);
        var item = items.get(0);
        assertThat(item.getTitle()).isEqualTo(board.getTitle());
        assertThat(item.getCompletedAt()).isNotNull();
        assertThat(item.isArchived()).isEqualTo(sellerFirst);
        assertThat(boardService.getPost(board.getId(), last).getCompletedAt()).isNotNull();
        if (sellerFirst) {
            assertThatIllegalArgumentException().isThrownBy(() -> boardService.getPost(board.getId(), outsider));
            assertThatIllegalArgumentException().isThrownBy(() -> boardService.getPost(board.getId(), null));
        }
        assertThat(sellerFirst ? item.getSellerNickname() : item.getBuyerNickname()).isEqualTo("탈퇴한 회원");
        userService.deleteUser(last.getEmail(), "test-password");
        assertThat(histories.existsById(board.getId())).isFalse();
    }

    @Test
    void legacyCompletionIsArchivedWithoutInventingCompletionDate() {
        setPassword(seller);
        board.setBuyer(wearer);
        board.setStatus("대여완료");
        boards.saveAndFlush(board);
        userService.deleteUser(seller.getEmail(), "test-password");
        var history = boardService.getRenterBoards(wearer, null);
        assertThat(history).hasSize(1);
        assertThat(history.get(0).getCompletedAt()).isNull();
        assertThat(boardService.getRenterBoards(wearer, "예약중")).isEmpty();
    }

    @Test
    void withdrawalHttpContractBlocksActiveRentalAndPreservesCompletedHistory() throws Exception {
        setPassword(seller);
        chat.confirmDeal(board.getId(), wearer.getId(), seller);
        boardService.updateStatus(board.getId(), "대여중", seller, null);
        var headers = new HttpHeaders();
        headers.setBearerAuth(JwtUtil.generateToken(seller.getEmail(), "ROLE_USER"));
        headers.setContentType(MediaType.APPLICATION_JSON);
        var request = new HttpEntity<>(Map.of("password", "test-password"), headers);
        var blocked = rest.exchange("/auth/delete", HttpMethod.DELETE, request, byte[].class);
        assertThat(blocked.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(mapper.readTree(blocked.getBody()).path("message").asText()).contains("반납 완료");
        boardService.updateStatus(board.getId(), "대여완료", seller, null);
        assertThat(rest.exchange("/auth/delete", HttpMethod.DELETE, request, String.class).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        headers.setBearerAuth(JwtUtil.generateToken(wearer.getEmail(), "ROLE_USER"));
        var result = rest.exchange("/board/my/renter", HttpMethod.GET, new HttpEntity<>(headers), byte[].class);
        assertThat(result.getStatusCode()).isEqualTo(HttpStatus.OK);
        var item = mapper.readTree(result.getBody()).path("items").get(0);
        assertThat(item.path("archived").asBoolean()).isTrue();
        assertThat(item.path("sellerNickname").asText()).isEqualTo("탈퇴한 회원");
        assertThat(item.path("completedAt").isTextual()).isTrue();
    }

    private User createUser(String role, String suffix) {
        User user = new User();
        user.setEmail(role + "-" + suffix + "@example.test");
        user.setNickname(role + "-" + suffix);
        user.setPassword("unused-test-password");
        user.setAddress("local-test");
        return users.saveAndFlush(user);
    }

    private ChatRoomResponseDto myRoom(User user) {
        return chat.getMyRooms(user).stream().filter(room -> room.getRoomId().equals(roomId)).findFirst().orElseThrow();
    }

    private String topic() { return "/topic/chat/" + roomId; }

    private Connected connect(User user, boolean sockJs) throws Exception {
        var socketClient = sockJs
                ? new SockJsClient(List.of(new WebSocketTransport(new StandardWebSocketClient())))
                : new StandardWebSocketClient();
        var client = new WebSocketStompClient(socketClient);
        var converter = new MappingJackson2MessageConverter();
        converter.setObjectMapper(mapper);
        client.setMessageConverter(converter);
        client.setDefaultHeartbeat(new long[]{0, 0});
        clients.add(client);
        var errors = new LinkedBlockingQueue<String>();
        var headers = new StompHeaders();
        headers.set("Authorization", "Bearer " + JwtUtil.generateToken(user.getEmail(), "ROLE_USER"));
        var session = client.connectAsync("ws://127.0.0.1:" + port + "/ws/chat", new WebSocketHttpHeaders(), headers,
                new StompSessionHandlerAdapter() {
                    @Override public Type getPayloadType(StompHeaders frameHeaders) { return byte[].class; }
                    @Override public void handleFrame(StompHeaders frameHeaders, Object payload) {
                        errors.add("STOMP ERROR: " + frameHeaders.getFirst("message"));
                    }
                    @Override public void handleException(StompSession s, StompCommand command, StompHeaders h,
                                                          byte[] payload, Throwable exception) {
                        errors.add(exception.toString());
                    }
                    @Override public void handleTransportError(StompSession s, Throwable exception) {
                        errors.add(exception.toString());
                    }
                }).get(10, TimeUnit.SECONDS);
        sessions.add(session);
        return new Connected(session, errors);
    }

    private <T> BlockingQueue<T> subscribe(StompSession session, String destination, Class<T> type) throws Exception {
        var ready = new CompletableFuture<Void>();
        var headers = new StompHeaders();
        headers.setId(UUID.randomUUID().toString());
        headers.setDestination(destination);
        subscriptionBarrier.subscriptions.put(headers.getId(), ready);
        BlockingQueue<T> received = new LinkedBlockingQueue<>();
        session.subscribe(headers, new QueueHandler<>(type, received));
        ready.get(5, TimeUnit.SECONDS);
        return received;
    }

    private record Connected(StompSession session, BlockingQueue<String> errors) { }
    private record QueueHandler<T>(Class<T> type, BlockingQueue<T> queue) implements StompFrameHandler {
        @Override public Type getPayloadType(StompHeaders headers) { return type; }
        @Override public void handleFrame(StompHeaders headers, Object payload) { queue.add(type.cast(payload)); }
    }
}
